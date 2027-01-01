package epochcraft.cn.qlogin;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** Offline migration from a local copy. Never reads cleartext password columns from a CSV. */
final class Migration {
    private static final int MAX_ROWS = 250000;
    private final Accounts accounts;
    private final Set<UUID> ids = new HashSet<>();
    private final Set<String> names = new HashSet<>();
    private final List<Row> rows = new ArrayList<>();
    private int conflicts, rejected, resetRequired, total;

    private static final class Row {
        UUID id;
        String name;
        String hash;
    }

    private Migration(Accounts accounts) {
        this.accounts = accounts;
    }

    static String run(Accounts accounts, Connection db, Path directory, String source, boolean apply)
            throws IOException, SQLException {
        Migration plan = new Migration(accounts);
        Path folder = directory.resolve("import");
        if (source.equals("csv")) plan.csv(folder.resolve("accounts.csv"));
        else if (source.equals("authme") || source.equals("authme-offline")) {
            plan.authMe(folder.resolve("authme.db"), source.endsWith("-offline"));
        } else throw new IOException("Unsupported migration source");
        String result = "eligible=" + plan.rows.size() + " existing=" + plan.conflicts +
                " rejected=" + plan.rejected + " resetRequired=" + plan.resetRequired;
        if (!apply) return "Preview " + result;
        if (plan.rejected != 0 || plan.rows.isEmpty()) return "No changes. " + result;
        Path backupDir = Files.createDirectories(directory.resolve("backups"));
        Path backup = backupDir.resolve("before-import-" + System.currentTimeMillis() + ".db");
        try (Statement st = db.createStatement()) {
            st.execute("VACUUM INTO '" + backup.toAbsolutePath().toString().replace("'", "''") + "'");
        }
        db.setAutoCommit(false);
        try {
            for (Row row : plan.rows) accounts.insert(row.id, row.name, row.hash, "");
            db.commit();
        } catch (SQLException | RuntimeException failure) {
            db.rollback();
            throw failure;
        } finally {
            db.setAutoCommit(true);
        }
        return "Imported " + result + " backup=" + backup.getFileName();
    }

    private void csv(Path file) throws IOException, SQLException {
        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            if (!"uuid,username,password_hash".equals(reader.readLine())) throw new IOException("Invalid CSV header");
            for (String line; (line = reader.readLine()) != null;) {
                if (line.isEmpty()) continue;
                String[] fields = line.split(",", -1);
                if (fields.length != 3) throw new IOException("Invalid CSV row");
                add(fields[0], fields[1], fields[2], false, false);
            }
        }
    }

    private void authMe(Path file, boolean offline) throws IOException, SQLException {
        if (!Files.isRegularFile(file)) throw new IOException("Missing AuthMe copy");
        try (Connection src = DriverManager.getConnection("jdbc:sqlite:" + file.toUri().toASCIIString() + "?mode=ro");
             Statement st = src.createStatement()) {
            st.execute("PRAGMA query_only=ON");
            st.execute("PRAGMA trusted_schema=OFF");
            try (ResultSet rs = st.executeQuery("SELECT * FROM authme")) {
                Set<String> columns = new HashSet<>();
                ResultSetMetaData meta = rs.getMetaData();
                for (int i = 1; i <= meta.getColumnCount(); i++) {
                    columns.add(meta.getColumnName(i).toLowerCase(Locale.ROOT));
                }
                while (rs.next()) {
                    String name = columns.contains("realname") ? rs.getString("realname") : null;
                    if (empty(name)) name = rs.getString("username");
                    String uuid = columns.contains("uuid") ? rs.getString("uuid") : null;
                    boolean protectedAccount = false;
                    for (String key : new String[]{"totp", "totpkey", "totp_key", "totpsecret", "totp_secret"}) {
                        if (columns.contains(key) && !empty(rs.getString(key))) protectedAccount = true;
                    }
                    add(uuid, name, rs.getString("password"), offline, protectedAccount);
                }
            }
        }
    }

    private static boolean empty(String value) {
        return value == null || value.trim().isEmpty();
    }

    private void add(String rawId, String name, String hash, boolean offline, boolean protectedAccount)
            throws IOException, SQLException {
        if (++total > MAX_ROWS) throw new IOException("Split the import into smaller files");
        if (!Accounts.supportedHash(hash)) {
            resetRequired++;
            rejected++;
            return;
        }
        if (protectedAccount || empty(name) || !name.matches("[a-zA-Z0-9_.-]{1,32}")) {
            rejected++;
            return;
        }
        Row row = new Row();
        if (empty(rawId) && offline) {
            row.id = UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
        } else {
            try {
                if (empty(rawId)) throw new IllegalArgumentException();
                row.id = UUID.fromString(rawId);
                if (!row.id.toString().equalsIgnoreCase(rawId)) throw new IllegalArgumentException();
            } catch (IllegalArgumentException invalid) {
                rejected++;
                return;
            }
        }
        if (!ids.add(row.id) || !names.add(name.toLowerCase(Locale.ROOT))) {
            rejected++;
        } else if (accounts.exists(row.id) || accounts.hasName(name)) {
            if (row.id.equals(accounts.find(name))) conflicts++;
            else rejected++;
        } else {
            row.name = name;
            row.hash = hash;
            rows.add(row);
        }
    }
}
