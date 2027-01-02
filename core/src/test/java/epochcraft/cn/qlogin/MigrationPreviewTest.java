package epochcraft.cn.qlogin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class MigrationPreviewTest {
    @TempDir Path directory;
    private final UUID id = UUID.randomUUID();
    private static final String HEADER = "uuid,username,password_hash";
    private static final String SAMPLE = "$2a$06$PiQp.CeKpqu5VD028iDKSuwbR/iSYqteilco55yTcsO50db682d2G";

    private static String row(UUID id, String name) {
        return id + "," + name + "," + SAMPLE;
    }

    private Path csv(String... records) throws Exception {
        Path copy = Files.createDirectories(directory.resolve("import")).resolve("accounts.csv");
        List<String> lines = new ArrayList<>();
        lines.add(HEADER);
        Collections.addAll(lines, records);
        return Files.write(copy, lines, StandardCharsets.UTF_8);
    }

    private static void privateReport(String text) {
        for (String field : Arrays.asList(SAMPLE, "Alex", "alex", "Sensitive", "192.0.2.3", "user@example.org",
                "seed-value", "123456", "untrusted", "\n", "\t", "\r", "\u001b"))
            assertFalse(text.contains(field), "Source field leaked");
        assertTrue(text.length() < 2048);
    }

    @Test void countsEveryRejectedRowAndNeverPrintsInput() throws Exception {
        UUID duplicate = UUID.randomUUID();
        Path copy = csv(row(id, "Alex"), row(id, "Other"), row(UUID.randomUUID(), "Alexx"),
                row(duplicate, "Sensitive"), row(duplicate, "OtherRepeat"),
                row(UUID.randomUUID(), "Max"), row(UUID.randomUUID(), "max"),
                UUID.randomUUID() + ",Unknown,untrusted", row(UUID.randomUUID(), "N\tame"),
                row(UUID.randomUUID(), String.join("", Collections.nCopies(100_000, "z"))),
                row(UUID.randomUUID(), "Valid"), row(UUID.randomUUID(), "a\u001bb"));
        try (Accounts db = new Accounts(directory)) {
            db.insert(id, "Owner", SAMPLE, "");
            db.insert(UUID.randomUUID(), "alexx", SAMPLE, "");
            byte[] input = Files.readAllBytes(copy);
            byte[] accounts = Files.readAllBytes(directory.resolve("players.db"));
            String report = db.migrate(false, "csv");
            privateReport(report);
            assertFalse(report.contains(id.toString()));
            for (String expected : Arrays.asList("eligible=1 existing=0 rejected=11", "uuidConflict=2",
                    "nameConflict=1", "caseDifference=3", "duplicate=6", "unknownHash=2", "manual=3",
                    "line2=uuidConflict,duplicate", "line5=duplicate"))
                assertTrue(report.contains(expected), report);
            assertTrue(db.migrate(true, "csv").startsWith("No changes"));
            assertFalse(db.hasName("Valid"));
            assertArrayEquals(input, Files.readAllBytes(copy));
            assertArrayEquals(accounts, Files.readAllBytes(directory.resolve("players.db")));
            assertFalse(Files.exists(directory.resolve("backups")));
            assertFalse(Files.exists(directory.resolve("qlogin.key")));
        }
    }

    @Test void reportIsBoundedAndCaseOnlyDifferencesNeedReview() throws Exception {
        String[] lines = new String[100];
        Arrays.fill(lines, UUID.randomUUID() + ",Sensitive,user@example.org");
        lines[0] = row(id, "alex");
        csv(lines);
        try (Accounts db = new Accounts(directory)) {
            db.insert(id, "Alex", SAMPLE, "");
            String report = db.migrate(false, "csv");
            privateReport(report);
            assertTrue(report.contains("line2=caseDifference"));
            assertTrue(report.contains("omitted=88"));
            assertFalse(report.contains("line14="));
            assertTrue(report.contains("rejected=100"));
            assertTrue(db.migrate(true, "csv").startsWith("No changes"));
        }
    }

    @Test void approvalIsOneShotTimeLimitedAndBindsBytesSourceAndDestination() throws Exception {
        AtomicLong now = new AtomicLong();
        Path file = csv(row(id, "Alex"));
        try (Accounts db = new Accounts(directory, now::get)) {
            assertTrue(db.migrate(true, "csv").startsWith("No changes"));
            db.migrate(false, "csv");
            assertTrue(db.migrate(true, "authme").startsWith("No changes"));
            assertTrue(db.migrate(true, "csv").startsWith("No changes"));
            db.migrate(false, "csv");
            Files.write(file, new byte[]{'\n'}, java.nio.file.StandardOpenOption.APPEND);
            assertTrue(db.migrate(true, "csv").startsWith("No changes"));
            db.migrate(false, "csv");
            now.addAndGet(TimeUnit.MINUTES.toNanos(10));
            assertTrue(db.migrate(true, "csv").startsWith("No changes"));
            db.migrate(false, "csv");
            db.insert(UUID.randomUUID(), "Another", SAMPLE, "");
            assertTrue(db.migrate(true, "csv").startsWith("No changes"));
            db.migrate(false, "csv");
            try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + directory.resolve("players.db"));
                 Statement stmt = conn.createStatement()) {
                stmt.execute("UPDATE players SET username='Updated'");
            }
            assertTrue(db.migrate(true, "csv").startsWith("No changes"));
            db.migrate(false, "csv");
            assertThrows(IOException.class, () -> db.migrate(false, "mysql"));
            assertTrue(db.migrate(true, "csv").startsWith("No changes"));
            assertFalse(db.exists(id));
            assertFalse(Files.exists(directory.resolve("backups")));
            assertTrue(db.migrate(false, "csv").contains("eligible=1"));
        }
        try (Accounts db = new Accounts(directory)) {
            assertTrue(db.migrate(true, "csv").startsWith("No changes"));
            assertTrue(db.migrate(false, "csv").contains("eligible=1"));
            assertTrue(db.migrate(true, "csv").startsWith("Imported"));
            assertTrue(db.migrate(true, "csv").startsWith("No changes"));
            assertTrue(db.migrate(false, "csv").contains("existing=1"));
        }
    }

    @Test void offlineFallbackNeverGuessesAnExistingPremiumMapping() throws Exception {
        Path copy = Files.createDirectories(directory.resolve("import")).resolve("authme.db");
        try (Accounts db = new Accounts(directory)) {
            try (Connection sqlite = DriverManager.getConnection("jdbc:sqlite:" + copy);
                 Statement st = sqlite.createStatement()) {
                st.execute("CREATE TABLE authme(username TEXT,realname TEXT,password TEXT,premiumUUID TEXT,totp TEXT)");
                st.execute("INSERT INTO authme VALUES('alex','Alex','" + SAMPLE + "','" + id + "',NULL)");
                st.execute("INSERT INTO authme VALUES('steve','Steve','" + SAMPLE + "',NULL,NULL)");
            }
            String report = db.migrate(false, "authme-offline");
            assertTrue(report.contains("eligible=1 existing=0 rejected=1"));
            assertTrue(report.contains("rowid1=manual"));
            assertTrue(db.migrate(true, "authme-offline").startsWith("No changes"));
            assertFalse(db.hasName("Steve"));
        }
    }

    @Test void rejectsIncompleteSnapshotsFieldsAndUnverifiedSources() throws Exception {
        Path copy = Files.createDirectories(directory.resolve("import")).resolve("authme.db");
        try (Accounts db = new Accounts(directory)) {
            try (Connection sqlite = DriverManager.getConnection("jdbc:sqlite:" + copy);
                 Statement st = sqlite.createStatement()) {
                st.execute("CREATE TABLE authme(username TEXT, realname TEXT, password TEXT, totp_secret TEXT,"
                        + " uuid TEXT, email TEXT, ip TEXT)");
                st.execute("INSERT INTO authme VALUES('alex','Alex','" + SAMPLE + "','seed-value','" + id
                        + "','user@example.org','192.0.2.3')");
                st.execute("INSERT INTO authme VALUES('sensitive','Other','" + SAMPLE + "',NULL,'"
                        + UUID.randomUUID() + "',NULL,NULL)");
                st.execute("INSERT INTO authme VALUES('Valid',NULL,'"
                        + PasswordReset.hash("sample-secret".toCharArray()) + "',NULL,'" + UUID.randomUUID() + "',NULL,NULL)");
                st.execute("INSERT INTO authme VALUES('Bad'||char(0),NULL,'untrusted',NULL,'',NULL,NULL)");
            }
            Path sidecar = Files.createFile(copy.resolveSibling("authme.db-wal"));
            assertThrows(IOException.class, () -> db.migrate(false, "authme"));
            Files.delete(sidecar);
            byte[] before = Files.readAllBytes(copy);
            String report = db.migrate(false, "authme-offline");
            privateReport(report);
            assertTrue(report.contains("old2FA=1"));
            assertTrue(report.contains("rowid1=old2FA"));
            assertTrue(report.contains("unknownHash=2"));
            assertTrue(report.contains("manual=2"));
            assertTrue(report.contains("rejected=4"));
            assertArrayEquals(before, Files.readAllBytes(copy));
            assertTrue(db.migrate(true, "authme-offline").startsWith("No changes"));
            try (Stream<Path> entries = Files.list(copy.getParent())) { assertEquals(1, entries.count()); }
            Files.write(copy, "unsupported database".getBytes(StandardCharsets.UTF_8));
            assertThrows(SQLException.class, () -> db.migrate(false, "authme"));
            assertFalse(db.exists(id));
        }
    }

    @Test void backupRestoresOriginalAccountAndEncryptedFactorsAndFailsClosedOnWrongKey() throws Exception {
        UUID next = UUID.randomUUID();
        String secret = Totp.generate();
        csv(row(id, "Alex"), row(next, "NewPlayer"));
        try (Accounts db = new Accounts(directory)) {
            db.insert(id, "Alex", SAMPLE, "");
            db.setFactor(id, "email", "user@example.org", -1);
            db.setFactor(id, "totp", secret, -1);
            Path key = directory.resolve("qlogin.key");
            byte[] original = Files.readAllBytes(key);
            db.migrate(false, "csv");
            Files.write(key, new byte[32]);
            assertThrows(IllegalStateException.class, () -> db.migrate(true, "csv"));
            assertFalse(db.hasName("NewPlayer"));
            Files.write(key, original);
            String plan = db.migrate(false, "csv");
            assertTrue(plan.contains("eligible=1 existing=1 rejected=0"));
            String result = db.migrate(true, "csv");
            assertTrue(result.startsWith("Imported"));
            assertTrue(db.exists(next));
            Path backup = directory.resolve("backups").resolve(result.split("backup=")[1]);
            assertArrayEquals(original, Files.readAllBytes(backup.resolve("qlogin.key")));
            try (Accounts restored = new Accounts(backup)) {
                assertEquals(id, restored.find("Alex"));
                assertEquals(secret, restored.factor(id, "totp"));
                assertEquals("user@example.org", restored.factor(id, "email"));
                assertFalse(restored.exists(next));
            }
        }
    }

    @Test void consoleOnlyAndAnyJoinOrReloadInvalidatesReview() throws Exception {
        csv(row(id, "Alex"));
        try (Gate gate = new Gate(directory)) {
            assertTrue(gate.console("migrate preview csv").get().contains("eligible=1"));
            Gate.Session player = gate.connect(UUID.randomUUID(), "Staff", "192.0.2.3");
            assertTrue(gate.console("migrate apply csv").get().contains("Disconnect"));
            assertTrue(player.command("/reg example-pass example-pass", true));
            gate.console("status").get();
            player.tick(s -> {}, s -> fail());
            assertFalse(player.locked());
            assertTrue(player.command("/qlogin migrate preview csv", true));
            gate.console("status").get();
            player.close();
            assertTrue(gate.console("migrate apply csv").get().startsWith("No changes"));
            assertTrue(gate.console("migrate preview csv").get().contains("eligible=1"));
            gate.console("reload").get();
            assertTrue(gate.console("migrate apply csv").get().startsWith("No changes"));
        }
    }
}
