package epochcraft.cn.qlogin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AccountsTest {
    @TempDir Path directory;
    private final UUID id = UUID.randomUUID();

    private static String hex(byte[] bytes) {
        StringBuilder text = new StringBuilder();
        for (byte b : bytes) text.append(String.format("%02x", b & 255));
        return text.toString();
    }

    private String storedHash(Connection db) throws SQLException {
        try (Statement query = db.createStatement();
             ResultSet row = query.executeQuery("SELECT password_hash FROM players")) {
            assertTrue(row.next());
            return row.getString(1);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"players.db", "loginmod.db"})
    void upgradesLegacyRowsOnlyAfterSuccessfulLogin(String filename) throws Exception {
        boolean split = filename.equals("loginmod.db");
        byte[] salt = new byte[32];
        Arrays.fill(salt, (byte) 35);
        String oldSalt = hex(salt).substring(0, 32);
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        sha.update(split ? oldSalt.getBytes(StandardCharsets.UTF_8) : salt);
        String digest = hex(sha.digest("sample".getBytes(StandardCharsets.UTF_8)));
        String saved = split ? digest : hex(salt) + "$" + digest;
        if (!split) {
            try (Accounts empty = new Accounts(directory)) {
                assertFalse(empty.exists(id));
            }
        }
        try (Connection db = DriverManager.getConnection("jdbc:sqlite:" + directory.resolve(filename))) {
            if (split) {
                try (Statement st = db.createStatement()) {
                    st.execute("CREATE TABLE players (uuid TEXT PRIMARY KEY, username TEXT NOT NULL," +
                            "password_hash TEXT NOT NULL, salt TEXT NOT NULL, last_ip TEXT, last_login TIMESTAMP," +
                            "registered_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
                }
            }
            String column = split ? "salt" : "register_time";
            try (PreparedStatement ps = db.prepareStatement(
                    "INSERT INTO players(uuid,username,password_hash," + column + ") VALUES(?,?,?,?)")) {
                ps.setString(1, id.toString());
                ps.setString(2, "TestPlayer");
                ps.setString(3, saved);
                ps.setString(4, split ? oldSalt : "100");
                ps.executeUpdate();
            }
            try (Accounts accounts = new Accounts(directory)) {
                assertEquals(id, accounts.find("testplayer"));
                assertFalse(accounts.verify(id, "incorrect"));
                assertEquals(saved, storedHash(db));
                assertTrue(accounts.verify(id, "sample"));
                assertTrue(storedHash(db).startsWith("pbkdf2$600000$"));
                accounts.success(id, "TestPlayer", "192.0.2.8");
                assertFalse(accounts.info(id).contains(storedHash(db)));
                accounts.change(id, "new-password");
                assertThrows(SQLException.class,
                        () -> accounts.register(id, "Duplicate", "ignored", "192.0.2.8"));
                assertEquals(id, accounts.find("TestPlayer"));
            }
        }
        try (Accounts accounts = new Accounts(directory)) {
            assertTrue(accounts.verify(id, "new-password"));
            accounts.unregister(id);
            assertFalse(accounts.exists(id));
        }
    }

    @Test
    void refusesToChooseBetweenExistingDatabases() throws Exception {
        Path first = Files.createFile(directory.resolve("players.db"));
        Path second = Files.createFile(directory.resolve("loginmod.db"));
        assertThrows(IOException.class, () -> new Accounts(directory));
        assertEquals(0, Files.size(first));
        assertEquals(0, Files.size(second));
    }

    @Test
    void neverSelectsAnAmbiguousAccountByName() throws Exception {
        try (Accounts accounts = new Accounts(directory)) {
            accounts.register(id, "First", "example-one", "192.0.2.8");
            accounts.register(UUID.randomUUID(), "FIRST", "example-two", "192.0.2.9");
            assertNull(accounts.find("first"));
        }
    }
}
