package top.chenray.qlogin;

import com.google.gson.Gson;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/** Confined to the database worker. Supports both QLogin 1.0 SQLite schemas. */
final class Accounts implements AutoCloseable {
    private final Connection db;
    private final boolean splitSalt;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Gson GSON = new Gson();

    Accounts(Path dir) throws SQLException, IOException {
        Files.createDirectories(dir);
        Path primary = dir.resolve("players.db");
        Path alternate = dir.resolve("loginmod.db");
        if (Files.exists(primary) && Files.exists(alternate)) {
            throw new IOException("Both players.db and loginmod.db exist. Back up both and select one database.");
        }
        splitSalt = Files.exists(alternate);
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            throw new SQLException("SQLite JDBC is missing", e);
        }
        db = DriverManager.getConnection("jdbc:sqlite:" + (splitSalt ? alternate : primary).toAbsolutePath());
        try (Statement st = db.createStatement()) {
            st.execute("PRAGMA busy_timeout=3000");
            if (!splitSalt) {
                st.execute("CREATE TABLE IF NOT EXISTS players (uuid TEXT PRIMARY KEY, username TEXT NOT NULL," +
                    " password_hash TEXT NOT NULL, register_time BIGINT NOT NULL, last_login BIGINT," +
                    " ip_history TEXT DEFAULT '[]', login_fail_count INTEGER DEFAULT 0, is_banned INTEGER DEFAULT 0," +
                    " ban_reason TEXT, ban_expiry BIGINT)");
            }
            st.executeQuery("SELECT uuid,username,password_hash,last_login," +
                (splitSalt ? "salt,last_ip,registered_at" : "register_time,ip_history,login_fail_count,is_banned,ban_expiry") +
                " FROM players LIMIT 0").close();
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
        if (splitSalt) return false;
        try (PreparedStatement ps = query("SELECT is_banned,ban_expiry FROM players WHERE uuid=?", id.toString());
             ResultSet r = ps.executeQuery()) {
            if (!r.next() || r.getInt(1) == 0) return false;
            long expiry = r.getLong(2);
            return expiry <= 0 || expiry > System.currentTimeMillis();
        }
    }

    UUID find(String name) throws SQLException {
        try (PreparedStatement ps = query("SELECT uuid FROM players WHERE username=? COLLATE NOCASE LIMIT 2", name);
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) return null;
            UUID id = UUID.fromString(rs.getString(1));
            return rs.next() ? null : id;
        }
    }

    String info(UUID id) throws SQLException {
        String cols = splitSalt ? "registered_at,last_ip" : "register_time,ip_history,login_fail_count";
        try (PreparedStatement ps = query("SELECT username,last_login," + cols + " FROM players WHERE uuid=?", id.toString());
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) return "";
            return rs.getString(1) + "  " + id + "  registered=" + rs.getString(3) +
                "  lastLogin=" + rs.getString(2) + "  IP=" + rs.getString(4) +
                (splitSalt ? "" : "  failures=" + rs.getInt(5));
        }
    }

    void unregister(UUID id) throws SQLException {
        if (update("DELETE FROM players WHERE uuid=?", id.toString()) != 1) throw new SQLException("Unknown player");
    }

    void register(UUID id, String name, String password, String ip) throws SQLException {
        long now = System.currentTimeMillis();
        String hash = createHash(password);
        if (splitSalt) {
            update("INSERT INTO players (uuid,username,password_hash,salt,last_ip,last_login) VALUES(?,?,?,?,?,?)",
                    id.toString(), name, hash, "", ip, now);
        } else {
            update("INSERT INTO players (uuid,username,password_hash,register_time,last_login,ip_history) VALUES(?,?,?,?,?,?)",
                    id.toString(), name, hash, now, now, GSON.toJson(Collections.singletonList(ip)));
        }
    }

    void change(UUID id, String password) throws SQLException {
        if (update("UPDATE players SET password_hash=?" + (splitSalt ? ",salt=''" : "") +
                " WHERE uuid=?", createHash(password), id.toString()) != 1) throw new SQLException("Unknown player");
    }

    void success(UUID id, String name, String ip) throws SQLException {
        long now = System.currentTimeMillis();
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
        if (saved.startsWith("pbkdf2$")) {
            String[] parts = saved.split("\\$", -1);
            if (parts.length != 4 || !parts[1].equals("600000")) return false;
            boolean match = MessageDigest.isEqual(derive(password, Base64.getDecoder().decode(parts[2])),
                    Base64.getDecoder().decode(parts[3]));
            if (!match) recordFailure(id);
            return match;
        }
        // Legacy accounts are upgraded only after a successful verification.
        if (!legacyMatches(password, saved, salt)) {
            recordFailure(id);
            return false;
        }
        change(id, password);
        return true;
    }

    private void recordFailure(UUID id) throws SQLException {
        if (!splitSalt) {
            update("UPDATE players SET login_fail_count=login_fail_count+1 WHERE uuid=?", id.toString());
        }
    }

    private static String createHash(String password) {
        byte[] salt = new byte[24];
        RANDOM.nextBytes(salt);
        Base64.Encoder enc = Base64.getEncoder();
        return "pbkdf2$600000$" + enc.encodeToString(salt) + "$" + enc.encodeToString(derive(password, salt));
    }

    private static byte[] derive(String password, byte[] salt) {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, 600000, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("PBKDF2 unavailable", e);
        } finally {
            spec.clearPassword();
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
