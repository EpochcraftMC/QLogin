package epochcraft.cn.qlogin;

import at.favre.lib.crypto.bcrypt.BCrypt;
import com.google.gson.Gson;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/** Confined to the database worker. Supports both mod schemas and existing Paper databases. */
final class Accounts implements AutoCloseable {
    private final Connection db;
    private final boolean splitSalt;
    private final boolean paper;
    private final SecretStore secrets;
    private final Path directory;
    private final String nameColumn;
    private final Migration migration;
    private static final Gson GSON = new Gson();

    Accounts(Path dir) throws SQLException, IOException {
        this(dir, System::nanoTime);
    }

    Accounts(Path dir, java.util.function.LongSupplier clock) throws SQLException, IOException {
        migration = new Migration(clock);
        Files.createDirectories(dir);
        directory = dir;
        secrets = new SecretStore(dir);
        Path primary = dir.resolve("players.db");
        Path alternate = dir.resolve("loginmod.db");
        Path plugin = dir.resolve("qlogin.db");
        int count = 0;
        for (Path file : new Path[]{primary, alternate, plugin}) {
            if (Files.exists(file)) count++;
        }
        if (count > 1) throw new IOException("Back up the existing QLogin databases and select one before starting.");
        paper = Files.exists(plugin);
        splitSalt = Files.exists(alternate);
        nameColumn = paper ? "name" : "username";
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            throw new SQLException("SQLite JDBC is missing", e);
        }
        db = DriverManager.getConnection("jdbc:sqlite:" + (paper ? plugin : splitSalt ? alternate : primary).toAbsolutePath());
        try (Statement st = db.createStatement()) {
            st.execute("PRAGMA busy_timeout=3000");
            st.execute("PRAGMA foreign_keys=ON");
            if (!splitSalt && !paper && count == 0) {
                st.execute("CREATE TABLE IF NOT EXISTS players (uuid TEXT PRIMARY KEY, username TEXT NOT NULL," +
                    " password_hash TEXT NOT NULL, register_time BIGINT NOT NULL, last_login BIGINT," +
                    " ip_history TEXT DEFAULT '[]', login_fail_count INTEGER DEFAULT 0, is_banned INTEGER DEFAULT 0," +
                    " ban_reason TEXT, ban_expiry BIGINT)");
            }
            st.executeQuery("SELECT uuid," + nameColumn + ",password_hash,last_login," +
                (paper ? "created_at" :
                (splitSalt ? "salt,last_ip,registered_at" : "register_time,ip_history,login_fail_count,is_banned,ban_expiry")) +
                " FROM players LIMIT 0").close();
            st.execute("CREATE TABLE IF NOT EXISTS qlogin_factors (uuid TEXT PRIMARY KEY REFERENCES players(uuid)" +
                    " ON DELETE CASCADE, email TEXT, totp TEXT, used_step BIGINT DEFAULT -1)");
            if (!Files.exists(dir.resolve("qlogin.key"))) {
                try (ResultSet rs = st.executeQuery("SELECT 1 FROM qlogin_factors WHERE email IS NOT NULL OR totp IS NOT NULL LIMIT 1")) {
                    if (rs.next()) throw new SQLException("Restore qlogin.key before starting QLogin");
                }
            }
        } catch (SQLException error) {
            db.close();
            throw error;
        }
    }

    private PreparedStatement query(String sql, Object... values) throws SQLException {
        PreparedStatement ps = db.prepareStatement(sql);
        try {
            for (int i = 0; i < values.length; i++) ps.setObject(i + 1, values[i]);
            return ps;
        } catch (SQLException e) {
            ps.close();
            throw e;
        }
    }

    private int update(String sql, Object... values) throws SQLException {
        try (PreparedStatement ps = query(sql, values)) {
            return ps.executeUpdate();
        }
    }

    boolean exists(UUID id) throws SQLException {
        try (PreparedStatement ps = query("SELECT 1 FROM players WHERE uuid=?", id.toString());
             ResultSet rs = ps.executeQuery()) {
            return rs.next();
        }
    }

    boolean banned(UUID id) throws SQLException {
        if (splitSalt || paper) return false;
        try (PreparedStatement ps = query("SELECT is_banned,ban_expiry FROM players WHERE uuid=?", id.toString());
             ResultSet r = ps.executeQuery()) {
            if (!r.next() || r.getInt(1) == 0) return false;
            long expiry = r.getLong(2);
            return expiry <= 0 || expiry > System.currentTimeMillis();
        }
    }

    UUID find(String name) throws SQLException {
        try (PreparedStatement ps = query("SELECT uuid FROM players WHERE " + nameColumn + "=? COLLATE NOCASE LIMIT 2", name);
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) return null;
            UUID id = UUID.fromString(rs.getString(1));
            return rs.next() ? null : id;
        }
    }

    String info(UUID id) throws SQLException {
        String registered = paper ? "created_at" : splitSalt ? "registered_at" : "register_time";
        try (PreparedStatement ps = query("SELECT " + nameColumn + ",last_login," + registered +
                " FROM players WHERE uuid=?", id.toString()); ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) return "";
            return rs.getString(1) + "  " + id + "  registered=" + rs.getString(3) +
                "  lastLogin=" + rs.getString(2) + "  email=" + (factor(id, "email") != null) +
                "  TOTP=" + (factor(id, "totp") != null);
        }
    }

    boolean hasName(String name) throws SQLException {
        try (PreparedStatement ps = query("SELECT 1 FROM players WHERE " + nameColumn + "=? COLLATE NOCASE", name);
             ResultSet rs = ps.executeQuery()) {
            return rs.next();
        }
    }

    boolean emailLinked(UUID id) throws SQLException {
        try (PreparedStatement ps = query("SELECT 1 FROM qlogin_factors WHERE uuid=? AND email IS NOT NULL", id.toString());
             ResultSet rs = ps.executeQuery()) {
            return rs.next();
        }
    }

    String factor(UUID id, String field) throws SQLException {
        try (PreparedStatement ps = query("SELECT email,totp FROM qlogin_factors WHERE uuid=?", id.toString());
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? secrets.open(id, field, rs.getString(field)) : null;
        }
    }

    void setFactor(UUID id, String field, String value, long step) throws SQLException {
        if (!field.equals("totp") && !field.equals("email")) throw new IllegalArgumentException();
        String sealed = value == null ? null : secrets.seal(id, field, value);
        update("INSERT OR IGNORE INTO qlogin_factors(uuid) VALUES(?)", id.toString());
        if (field.equals("totp")) {
            update("UPDATE qlogin_factors SET totp=?,used_step=? WHERE uuid=?", sealed, step, id.toString());
        } else {
            update("UPDATE qlogin_factors SET email=? WHERE uuid=?", sealed, id.toString());
        }
    }

    boolean consumeCode(UUID id, String input, long now) throws SQLException {
        String secret = factor(id, "totp");
        if (secret == null) return false;
        long step = Totp.match(secret, input, now);
        return step >= 0 && update("UPDATE qlogin_factors SET used_step=? WHERE uuid=? AND used_step<?",
                step, id.toString(), step) == 1;
    }

    /** Only probe readable tables and a single encrypted row. Keep all values local. */
    String diagnose(Settings settings) {
        String database = "unavailable", key = "unchecked";
        try (Statement st = db.createStatement()) {
            try (ResultSet rs = st.executeQuery("SELECT uuid," + nameColumn + " FROM players LIMIT 1")) {
                rs.next();
            }
            try (ResultSet rs = st.executeQuery("SELECT uuid,email,totp FROM qlogin_factors "
                    + "WHERE email IS NOT NULL OR totp IS NOT NULL LIMIT 1")) {
                boolean used = rs.next();
                database = "readable";
                key = "check-backup";
                Path file = directory.resolve("qlogin.key");
                if (Files.notExists(file, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                    key = used ? "missing-restore-backup" : "unused";
                } else if (Files.isRegularFile(file, java.nio.file.LinkOption.NOFOLLOW_LINKS) && Files.size(file) == 32) {
                    // Do not trust a key cached before an administrator moved the file.
                    SecretStore probe = new SecretStore(directory);
                    if (used) {
                        UUID owner = UUID.fromString(rs.getString(1));
                        probe.open(owner, "email", rs.getString(2));
                        probe.open(owner, "totp", rs.getString(3));
                        key = "sample-ok";
                    } else if (Files.isReadable(file)) {
                        key = "readable-unused";
                    }
                }
            }
        } catch (SQLException | IOException | RuntimeException unavailable) {
            // Omit paths, values and driver or provider exception messages.
        }
        return settings.text("admin.doctor", database, key, settings.legacyConfig ? "legacy" : "1",
                settings.require_verified_identity, settings.premium_auto_login, settings.floodgate_auto_login,
                settings.totp_enrollment, settings.email_enabled);
    }

    String migrate(boolean apply, String source) throws IOException, SQLException {
        return migration.run(this, db, directory, nameColumn,
                paper ? "qlogin.db" : splitSalt ? "loginmod.db" : "players.db", source, apply);
    }

    void discardPreview() {
        migration.invalidate();
    }

    void unregister(UUID id) throws SQLException {
        if (update("DELETE FROM players WHERE uuid=?", id.toString()) != 1) throw new SQLException("Unknown player");
    }

    void register(UUID id, String name, String password, String ip) throws SQLException {
        insert(id, name, PasswordReset.hash(password.toCharArray()), ip);
    }

    void insert(UUID id, String name, String hash, String ip) throws SQLException {
        long now = System.currentTimeMillis();
        if (paper) {
            update("INSERT INTO players(uuid,name,password_hash,created_at,last_login) VALUES(?,?,?,?,?)",
                    id.toString(), name, hash, now, now);
        } else if (splitSalt) {
            update("INSERT INTO players (uuid,username,password_hash,salt,last_ip,last_login) VALUES(?,?,?,?,?,?)",
                    id.toString(), name, hash, "", ip, now);
        } else {
            update("INSERT INTO players (uuid,username,password_hash,register_time,last_login,ip_history) VALUES(?,?,?,?,?,?)",
                    id.toString(), name, hash, now, now, GSON.toJson(Collections.singletonList(ip)));
        }
    }

    void change(UUID id, String password) throws SQLException {
        replaceHash(id, PasswordReset.hash(password.toCharArray()));
    }

    void replaceHash(UUID id, String hash) throws SQLException {
        if (update("UPDATE players SET password_hash=?" + (splitSalt ? ",salt=''" : "") +
                " WHERE uuid=?", hash, id.toString()) != 1) throw new SQLException("Unknown player");
    }

    void success(UUID id, String name, String ip) throws SQLException {
        long now = System.currentTimeMillis();
        if (paper) {
            update("UPDATE players SET name=?,last_login=? WHERE uuid=?", name, now, id.toString());
            return;
        }
        if (splitSalt) {
            update("UPDATE players SET username=?,last_ip=?,last_login=? WHERE uuid=?", name, ip, now, id.toString());
            return;
        }
        List<String> ips = new ArrayList<>();
        try (PreparedStatement ps = query("SELECT ip_history FROM players WHERE uuid=?", id.toString());
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                String[] history = GSON.fromJson(rs.getString(1), String[].class);
                if (history != null) Collections.addAll(ips, history);
            }
        }
        ips.remove(ip);
        ips.add(ip);
        update("UPDATE players SET username=?,last_login=?,ip_history=?,login_fail_count=0 WHERE uuid=?",
            name, now, GSON.toJson(ips.subList(Math.max(0, ips.size() - 10), ips.size())), id.toString());
    }

    boolean verify(UUID id, String password) throws SQLException {
        String saved, salt;
        try (PreparedStatement ps = query("SELECT password_hash," + (splitSalt ? "salt" : "NULL") +
                " FROM players WHERE uuid=?", id.toString()); ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) return false;
            saved = rs.getString(1);
            salt = rs.getString(2);
        }
        if (saved == null || saved.isEmpty()) return false;
        if (saved.startsWith("pbkdf2$")) {
            String[] parts = saved.split("\\$", -1);
            if (parts.length != 4 || !parts[1].equals("600000")) return false;
            boolean match = MessageDigest.isEqual(PasswordReset.derive(password.toCharArray(), Base64.getDecoder().decode(parts[2])),
                    Base64.getDecoder().decode(parts[3]));
            if (!match) recordFailure(id);
            return match;
        }
        // Legacy accounts are upgraded only after a successful verification.
        if (!(saved.startsWith("$2") ? bcryptMatches(password, saved) :
                saved.startsWith("$SHA$") ? authMeMatches(password, saved) :
                saved.startsWith("$argon2id$") ? ArgonPassword.matches(password, saved) :
                saved.startsWith(DirectAuthPassword.PREFIX) ? DirectAuthPassword.matches(password, saved) :
                saved.contains(":") ? paperMatches(password, saved) : legacyMatches(password, saved, salt != null && salt.isEmpty() ? null : salt))) {
            recordFailure(id);
            return false;
        }
        change(id, password);
        return true;
    }

    private void recordFailure(UUID id) throws SQLException {
        if (!splitSalt && !paper) {
            update("UPDATE players SET login_fail_count=login_fail_count+1 WHERE uuid=?", id.toString());
        }
    }

    private static byte[] hex(String s) {
        if (s.length() != 64 || !s.matches("[0-9a-fA-F]+")) {
            throw new IllegalArgumentException("Invalid stored value");
        }
        byte[] bytes = new byte[32];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        }
        return bytes;
    }

    static boolean supportedHash(String hash) {
        if (hash == null) return false;
        if (hash.startsWith("$2")) {
            // Bound the work on the single database worker before invoking the verifier.
            return hash.matches("\\$2[aby]\\$(0[4-9]|1[0-4])\\$[./A-Za-z0-9]{53}");
        }
        return hash.matches("\\$SHA\\$[0-9a-fA-F]{8,64}\\$[0-9a-fA-F]{64}") ||
                hash.matches("[0-9a-fA-F]{32}:[0-9a-fA-F]{64}") ||
                hash.matches("[0-9a-fA-F]{64}\\$[0-9a-fA-F]{64}") ||
                hash.matches("pbkdf2\\$600000\\$[A-Za-z0-9+/]{32}\\$[A-Za-z0-9+/]{43}=");
    }

    private static boolean bcryptMatches(String password, String saved) {
        if (!supportedHash(saved) || password.getBytes(StandardCharsets.UTF_8).length > 72) return false;
        char[] input = password.toCharArray();
        try {
            return BCrypt.verifyer().verify(input, saved).verified;
        } catch (IllegalArgumentException invalid) {
            return false;
        } finally {
            java.util.Arrays.fill(input, '\0');
        }
    }

    private static boolean authMeMatches(String password, String saved) {
        if (!supportedHash(saved)) return false;
        try {
            String[] parts = saved.split("\\$");
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            StringBuilder first = new StringBuilder();
            for (byte b : sha.digest(password.getBytes(StandardCharsets.UTF_8))) {
                first.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
            }
            byte[] actual = sha.digest(first.append(parts[2]).toString().getBytes(StandardCharsets.UTF_8));
            return MessageDigest.isEqual(actual, hex(parts[3]));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean paperMatches(String password, String saved) {
        if (!supportedHash(saved)) return false;
        try {
            String[] parts = saved.split(":");
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            // QLoginPaper 1.1 used the JVM default encoding.
            sha.update(parts[0].getBytes(Charset.defaultCharset()));
            return MessageDigest.isEqual(hex(parts[1]), sha.digest(password.getBytes(Charset.defaultCharset())));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean legacyMatches(String password, String saved, String salt) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            if (salt != null) {
                if (salt.isEmpty()) return false;
                sha.update(salt.getBytes(StandardCharsets.UTF_8));
            } else {
                String[] parts = saved.split("\\$", -1);
                if (parts.length != 2) return false;
                sha.update(hex(parts[0]));
                saved = parts[1];
            }
            return MessageDigest.isEqual(hex(saved), sha.digest(password.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    @Override
    public void close() throws SQLException {
        db.close();
    }
}
