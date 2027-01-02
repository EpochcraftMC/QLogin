package epochcraft.cn.qlogin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Arrays;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class MigrationTest {
    @TempDir Path directory;
    private final UUID id = UUID.randomUUID();

    private static String digest(String value) throws Exception {
        StringBuilder result = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))) {
            result.append(String.format("%02x", b & 255));
        }
        return result.toString();
    }

    private Connection open(String name) throws Exception {
        Class.forName("org.sqlite.JDBC");
        return DriverManager.getConnection("jdbc:sqlite:" + directory.resolve(name));
    }

    @Test void paperAccountsAreUpgradedInPlaceOnlyAfterCorrectPassword() throws Exception {
        String salt = "0123456789ABCDEF0123456789ABCDEF";
        String hash = salt + ":" + digest(salt + "old-pass").toUpperCase(java.util.Locale.ROOT);
        try (Connection db = open("qlogin.db"); Statement st = db.createStatement()) {
            st.execute("CREATE TABLE players(uuid TEXT PRIMARY KEY,name TEXT NOT NULL,password_hash TEXT NOT NULL," +
                    "last_login BIGINT DEFAULT 0, created_at BIGINT NOT NULL)");
            st.execute("INSERT INTO players VALUES('" + id + "','Alex','" + hash + "',11,12)");
            try (Accounts accounts = new Accounts(directory)) {
                assertFalse(accounts.verify(id, "wrong"));
                try (ResultSet row = st.executeQuery("SELECT password_hash FROM players")) {
                    assertTrue(row.next());
                    assertEquals(hash, row.getString(1));
                }
                assertTrue(accounts.verify(id, "old-pass"));
                accounts.success(id, "Alex", "192.0.2.5");
                assertEquals(id, accounts.find("alex"));
                assertFalse(accounts.info(id).contains(hash));
                try (ResultSet row = st.executeQuery("SELECT password_hash,created_at FROM players")) {
                    assertTrue(row.next());
                    assertTrue(row.getString(1).startsWith("pbkdf2$"));
                    assertEquals(12, row.getLong(2));
                }
                accounts.register(UUID.randomUUID(), "Steve", "new-pass", "192.0.2.8");
            }
        }
        assertFalse(Files.exists(directory.resolve("players.db")));
    }

    private String authMeHash() throws Exception {
        String salt = "9a054cbc89e4abed";
        return "$SHA$" + salt + "$" + digest(digest("old-pass") + salt);
    }

    @Test void authMeRequiresExplicitOfflineMappingAndPreservesSource() throws Exception {
        Files.createDirectory(directory.resolve("import"));
        try (Connection src = open("import/authme.db"); Statement st = src.createStatement()) {
            st.execute("CREATE TABLE authme(username TEXT,realname TEXT,password TEXT,totp TEXT)");
            st.execute("INSERT INTO authme VALUES('alex','Alex','" + authMeHash() + "',NULL)");
        }
        byte[] before = Files.readAllBytes(directory.resolve("import/authme.db"));
        try (Accounts db = new Accounts(directory)) {
            assertTrue(db.migrate(false, "authme").contains("rejected=1"));
            assertTrue(db.migrate(false, "authme-offline").contains("eligible=1"));
            assertFalse(db.hasName("Alex"));
            assertTrue(db.migrate(true, "authme-offline").startsWith("Imported"));
            UUID player = UUID.nameUUIDFromBytes("OfflinePlayer:Alex".getBytes(StandardCharsets.UTF_8));
            assertFalse(db.verify(player, "wrong"));
            assertTrue(db.verify(player, "old-pass"));
            assertTrue(db.migrate(false, "authme-offline").contains("existing=1"));
            try (Stream<Path> backups = Files.list(directory.resolve("backups"))) {
                assertEquals(1, backups.count());
            }
        }
        assertArrayEquals(before, Files.readAllBytes(directory.resolve("import/authme.db")));
    }

    @Test void neverDropsImportedSecondFactorsOrAcceptsPartialImports() throws Exception {
        Files.createDirectory(directory.resolve("import"));
        try (Connection src = open("import/authme.db"); Statement st = src.createStatement()) {
            st.execute("CREATE TABLE authme(username TEXT,password TEXT,totp TEXT)");
            st.execute("INSERT INTO authme VALUES('Alex','" + authMeHash() + "','existing-factor')");
        }
        try (Accounts db = new Accounts(directory)) {
            assertTrue(db.migrate(false, "authme-offline").contains("rejected=1"));
            assertFalse(db.hasName("Alex"));
            Path csv = directory.resolve("import/accounts.csv");
            Files.write(csv, Arrays.asList("uuid,username,password_hash", id + ",Alex," + authMeHash(),
                    UUID.randomUUID() + ",Steve,unsupported"), StandardCharsets.UTF_8);
            assertTrue(db.migrate(false, "csv").contains("rejected=1"));
            assertFalse(db.hasName("Alex"));
            Files.write(csv, Arrays.asList("uuid,username,password_hash", id + ",Alex," + authMeHash()),
                    StandardCharsets.UTF_8);
            assertTrue(db.migrate(false, "csv").contains("eligible=1"));
            assertTrue(db.migrate(true, "csv").startsWith("Imported"));
            assertTrue(db.verify(id, "old-pass"));
        }
    }

    @Test void authMeBcryptIsVerifiedBeforeUpgradeAndUnrecognizedRowsRequireReset() throws Exception {
        Files.createDirectory(directory.resolve("import"));
        String sample = "$2a$06$PiQp.CeKpqu5VD028iDKSuwbR/iSYqteilco55yTcsO50db682d2G";
        try (Connection src = open("import/authme.db"); Statement st = src.createStatement()) {
            st.execute("CREATE TABLE authme(uuid TEXT,username TEXT,password TEXT)");
            st.execute("INSERT INTO authme VALUES('" + id + "','Alex','" + sample + "')");
        }
        try (Accounts db = new Accounts(directory)) {
            assertTrue(db.migrate(false, "authme").contains("eligible=1"));
            assertTrue(db.migrate(true, "authme").startsWith("Imported"));
            assertFalse(db.verify(id, "wrong"));
            assertFalse(db.verify(id, String.join("", java.util.Collections.nCopies(73, "x"))));
            try (Connection check = open("players.db"); Statement st = check.createStatement()) {
                try (ResultSet rs = st.executeQuery("SELECT password_hash FROM players")) {
                    assertTrue(rs.next());
                    assertEquals(sample, rs.getString(1));
                }
                assertTrue(db.verify(id, "Example-User"));
                try (ResultSet rs = st.executeQuery("SELECT password_hash FROM players")) {
                    assertTrue(rs.next());
                    assertTrue(rs.getString(1).startsWith("pbkdf2$600000$"));
                }
            }
            for (String prefix : new String[]{"$2b$", "$2y$"}) {
                UUID other = UUID.randomUUID();
                db.insert(other, "User" + prefix.charAt(2), prefix + sample.substring(4), "");
                assertTrue(db.verify(other, "Example-User"));
            }
            assertFalse(Accounts.supportedHash(sample.replace("$06$", "$30$")));
            Files.write(directory.resolve("import/accounts.csv"), Arrays.asList("uuid,username,password_hash",
                    UUID.randomUUID() + ",Unknown,unsupported"), StandardCharsets.UTF_8);
            assertTrue(db.migrate(false, "csv").contains("resetRequired=1"));
            assertFalse(db.hasName("Unknown"));
        }
    }

    @Test void rollsBackAnInterruptedImport() throws Exception {
        Files.createDirectory(directory.resolve("import"));
        Files.write(directory.resolve("import/accounts.csv"), Arrays.asList("uuid,username,password_hash",
                id + ",Alex," + authMeHash(), UUID.randomUUID() + ",Steve," + authMeHash()), StandardCharsets.UTF_8);
        try (Accounts accounts = new Accounts(directory);
             Connection db = open("players.db"); Statement st = db.createStatement()) {
            st.execute("CREATE TRIGGER abort_second BEFORE INSERT ON players WHEN new.username='Steve' " +
                    "BEGIN SELECT RAISE(ABORT, 'test'); END");
            assertTrue(accounts.migrate(false, "csv").contains("eligible=2"));
            assertThrows(java.sql.SQLException.class, () -> accounts.migrate(true, "csv"));
            assertFalse(accounts.hasName("Alex"));
            assertFalse(accounts.hasName("Steve"));
        }
    }
}
