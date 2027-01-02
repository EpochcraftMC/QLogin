package epochcraft.cn.qlogin;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/** Single-use preview, confined to the database worker of one running server. */
final class Migration {
    private static final long LIMIT = 256L * 1024 * 1024;
    private static final long TTL = TimeUnit.MINUTES.toNanos(10);
    private static final String REVIEW = "No changes. Run a new clean preview for this source.";
    private final LongSupplier clock;
    private Preview preview;

    Migration(LongSupplier clock) { this.clock = clock; }

    private static final class Preview {
        final String source;
        final byte[] file, rows;
        final long deadline, changes, version;

        Preview(String source, byte[] file, MigrationPlan plan, long now, Connection db) throws SQLException {
            this.source = source;
            this.file = file;
            this.rows = plan.fingerprint(sha256());
            deadline = now + TTL;
            changes = value(db, "SELECT total_changes()");
            version = value(db, "PRAGMA data_version");
        }

        boolean current(Connection db, long now) throws SQLException {
            return now - deadline < 0 && changes == value(db, "SELECT total_changes()")
                    && version == value(db, "PRAGMA data_version");
        }
    }

    private static long value(Connection db, String sql) throws SQLException {
        try (Statement st = db.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            if (!rs.next()) throw new SQLException("Missing database state");
            return rs.getLong(1);
        }
    }

    void invalidate() { preview = null; }

    String run(Accounts accounts, Connection db, Path directory, String column, String database,
               String source, boolean apply) throws IOException, SQLException {
        Preview approved = preview;
        invalidate();
        MigrationSource adapter = MigrationSource.select(source);
        if (apply && (approved == null || !source.equals(approved.source)
                || !approved.current(db, clock.getAsLong()))) return REVIEW;
        Path folder = directory.resolve("import");
        if (!Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Missing import directory");
        Path file = folder.resolve(adapter.file());
        Path companion = adapter.companion() == null ? null : folder.resolve(adapter.companion());
        byte[] before = inputs(file, companion);
        if (apply && !MessageDigest.isEqual(approved.file, before)) return REVIEW;
        MigrationPlan plan = new MigrationPlan(adapter);
        adapter.read(file, plan);
        if (!MessageDigest.isEqual(before, inputs(file, companion))) return REVIEW;
        plan.compare(db, column);
        String result = plan.report();
        if (!apply) {
            if (plan.ready()) preview = new Preview(source, before, plan, clock.getAsLong(), db);
            return "Preview " + result + (plan.ready() ? " validMinutes=10" : " apply=blocked");
        }
        if (!plan.ready() || !MessageDigest.isEqual(approved.rows, plan.fingerprint(sha256()))
                || !approved.current(db, clock.getAsLong())) return REVIEW;
        Path backup = backup(db, directory, database);
        db.setAutoCommit(false);
        boolean finished = false;
        try {
            // Start the destination read transaction before checking its change counter.
            value(db, "SELECT count(*) FROM players");
            if (!approved.current(db, clock.getAsLong()) || !MessageDigest.isEqual(before, inputs(file, companion))) {
                db.rollback();
                finished = true;
                return REVIEW;
            }
            plan.insert(accounts);
            db.commit();
            finished = true;
        } catch (IOException | SQLException | RuntimeException failure) {
            // Never let setAutoCommit(true) implicitly commit after a failed rollback.
            try {
                db.rollback();
                finished = true;
            } catch (SQLException rollback) {
                failure.addSuppressed(rollback);
                db.close();
            }
            throw failure;
        } finally {
            if (finished) db.setAutoCommit(true);
        }
        return "Imported " + result + " backup=" + backup.getFileName();
    }

    private static MessageDigest sha256() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException unavailable) { throw new IllegalStateException(unavailable); }
    }

    // The identity file is part of the approval, even when a spelling change decodes to the same UUID.
    private static byte[] inputs(Path file, Path companion) throws IOException {
        byte[] primary = fingerprint(file);
        if (companion == null) return primary;
        MessageDigest all = sha256();
        all.update(primary);
        return all.digest(fingerprint(companion));
    }

    private static byte[] fingerprint(Path file) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > LIMIT)
            throw new IOException("Expected a bounded source copy");
        for (String ext : new String[]{"-wal", "-shm", "-journal"}) {
            if (!Files.notExists(file.resolveSibling(file.getFileName() + ext), LinkOption.NOFOLLOW_LINKS))
                throw new IOException("Use a standalone offline snapshot");
        }
        MessageDigest digest = sha256();
        try (InputStream stream = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            byte[] buffer = new byte[64 * 1024];
            long size = 0;
            for (int n; (n = stream.read(buffer)) != -1;) {
                if ((size += n) > LIMIT) throw new IOException("Source too large");
                digest.update(buffer, 0, n);
            }
        }
        return digest.digest();
    }

    private static Path privateDirectory(Path path) throws IOException {
        if (path.getFileSystem().supportedFileAttributeViews().contains("posix"))
            return Files.createDirectory(path, PosixFilePermissions.asFileAttribute(
                    PosixFilePermissions.fromString("rwx------")));
        return Files.createDirectory(path);
    }

    private static Path backup(Connection db, Path directory, String database) throws IOException, SQLException {
        Path parent = directory.resolve("backups");
        if (Files.notExists(parent, LinkOption.NOFOLLOW_LINKS)) privateDirectory(parent);
        if (!Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Invalid backup directory");
        String name = "before-import-" + System.currentTimeMillis() + "-" + UUID.randomUUID();
        Path temporary = privateDirectory(parent.resolve(".incomplete-" + name));
        Path key = directory.resolve("qlogin.key");
        Path copied = temporary.resolve("qlogin.key");
        Path snapshot = temporary.resolve(database);
        try {
            if (!Files.notExists(key, LinkOption.NOFOLLOW_LINKS)) {
                if (!Files.isRegularFile(key, LinkOption.NOFOLLOW_LINKS) || Files.size(key) != 32)
                    throw new IOException("Invalid key file");
                Files.copy(key, copied, LinkOption.NOFOLLOW_LINKS);
                if (!Files.isRegularFile(copied, LinkOption.NOFOLLOW_LINKS) || Files.size(copied) != 32)
                    throw new IOException("Invalid key copy");
            }
            // Read the new copy, never a cached key. Reject incomplete or mismatched recovery sets.
            SecretStore backupSecrets = new SecretStore(temporary);
            try (Statement st = db.createStatement()) {
                try (ResultSet rs = st.executeQuery("SELECT uuid,email,totp FROM qlogin_factors "
                        + "WHERE email IS NOT NULL OR totp IS NOT NULL")) {
                    while (rs.next()) {
                        UUID id = UUID.fromString(rs.getString(1));
                        backupSecrets.open(id, "email", rs.getString(2));
                        backupSecrets.open(id, "totp", rs.getString(3));
                    }
                }
                st.execute("VACUUM INTO '" + snapshot.toAbsolutePath().toString().replace("'", "''") + "'");
            }
            if (!Files.isRegularFile(snapshot, LinkOption.NOFOLLOW_LINKS) || Files.size(snapshot) == 0)
                throw new IOException("Missing database snapshot");
            return Files.move(temporary, parent.resolve(name));
        } catch (IOException | SQLException | RuntimeException error) {
            Files.deleteIfExists(snapshot);
            Files.deleteIfExists(copied);
            Files.deleteIfExists(temporary);
            throw error;
        }
    }
}
