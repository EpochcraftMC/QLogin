package epochcraft.cn.qlogin;

import at.favre.lib.crypto.bcrypt.BCrypt;
import com.password4j.Argon2Function;
import com.password4j.types.Argon2;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.Base64;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Synthetic SQLite copies with the field layouts in docs/migration-sources.md. */
class SourceCompatibilityTest {
    @TempDir Path dir;
    private static final String PASS = "test-only-pass";
    private static final UUID ID = UUID.nameUUIDFromBytes("OfflinePlayer:Alex".getBytes(StandardCharsets.UTF_8));
    private static final String COST10 = BCrypt.with(BCrypt.Version.VERSION_2A).hashToString(10, PASS.toCharArray());
    private static final String COST12 = BCrypt.with(BCrypt.Version.VERSION_2A).hashToString(12, PASS.toCharArray());
    private static final String CORE = BCrypt.with(BCrypt.Version.VERSION_2B).hashToString(12, PASS.toCharArray());
    private static final String EASY = "{\"password\":\"" + COST12 + "\",\"data_version\":1,"
            + "\"otp_enabled\":false,\"login_tries\":0,\"online_account\":\"FALSE\",\"passkeys\":[],"
            + "\"session_token_hash\":\"private-marker\",\"last_ip\":\"192.0.2.57\"}";

    private static String argon(int memory, int iterations, int length) {
        return Argon2Function.getInstance(memory, iterations, 1, length, Argon2.ID)
                .hash(PASS, "fixture-salt-123").getResult();
    }

    private static String direct(int cost) throws Exception {
        byte[] salt = new byte[16];
        Arrays.fill(salt, (byte) 8);
        byte[] digest = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(new PBEKeySpec(PASS.toCharArray(), salt, cost, 256)).getEncoded();
        return Base64.getEncoder().encodeToString(salt) + ":" + Base64.getEncoder().encodeToString(digest);
    }

    private void sql(Path path, String... commands) throws Exception {
        Class.forName("org.sqlite.JDBC");
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + path); Statement st = c.createStatement()) {
            for (String command : commands) st.execute(command);
        }
    }

    private Path fixture(String mode) throws Exception {
        MigrationSource source = MigrationSource.select(mode);
        Path folder = Files.createDirectories(dir.resolve("import"));
        Path copy = folder.resolve(source.file());
        if (source.companion() != null) Files.write(folder.resolve(source.companion()),
                Arrays.asList("uuid,username", ID + ",Alex"), StandardCharsets.UTF_8);
        switch (mode) {
            case "mixauth-export": case "beaconauth-export":
                Files.write(copy, Arrays.asList(exportHeader(mode), exportRow(mode, "Alex")), StandardCharsets.UTF_8);
                break;
            case "openlogin-offline":
                sql(copy, "CREATE TABLE openlogin(name TEXT,realname TEXT,password TEXT,address TEXT,lastlogin INTEGER,regdate INTEGER)",
                        "INSERT INTO openlogin VALUES('alex','Alex','" + COST10 + "','192.0.2.57',10,10)");
                break;
            case "simpleauth-offline":
                sql(copy, "CREATE TABLE players(uuid TEXT PRIMARY KEY,username TEXT NOT NULL,password_hash TEXT NOT NULL,last_login INTEGER)",
                        "INSERT INTO players VALUES('alex','alex','" + COST12 + "',22)",
                        "CREATE TABLE remember_sessions(username,ip_address,expires_at)",
                        "INSERT INTO remember_sessions VALUES('alex','192.0.2.57',4000000000)");
                break;
            case "directauth-offline":
                sql(copy, "PRAGMA user_version=2", "CREATE TABLE users(username TEXT PRIMARY KEY,passwordHash TEXT NOT NULL,"
                                + "isPremium INTEGER DEFAULT 0,onlineUUID TEXT,registrationIp TEXT,offlineUUID TEXT,playerUUID TEXT)",
                        "INSERT INTO users(username,passwordHash) VALUES('alex','" + direct(100000) + "')");
                break;
            case "librelogin": case "libreloginnext":
                boolean next = mode.equals("libreloginnext");
                sql(copy, "CREATE TABLE librepremium_data(uuid TEXT PRIMARY KEY,premium_uuid,hashed_password,salt,algo,"
                                + "last_nickname,joined,last_seen,secret,ip,last_authentication,last_server,email"
                                + (next ? ",recovery_codes,discord_id,discord_flags INTEGER DEFAULT 0" : "") + ")",
                        "INSERT INTO librepremium_data(uuid,hashed_password,salt,algo,last_nickname) VALUES('" + ID
                                + "'," + (next ? "'" + COST10 + "',NULL" :
                                "'10$" + COST10.substring(29) + "','" + COST10.substring(7,29) + "'") + ",'BCrypt-2A','Alex')");
                break;
            case "authcore":
                sql(copy, "CREATE TABLE USERS(uuid TEXT PRIMARY KEY,username,password,authSecret,mode,ipAddress,"
                                + "passwordEncryption,userCreatedMs,registeredMs,registrationAddress,recoveryCodes,"
                                + "lockUntilMs,email,nickname,deviceFingerprint,trustedUntilMs,discordId)",
                        "INSERT INTO USERS(uuid,username,password,mode,passwordEncryption) VALUES('" + ID
                                + "','Alex','" + CORE + "','offline-mode','bcrypt')");
                break;
            case "loongauth":
                sql(copy, "PRAGMA application_id=0x4c414431", "PRAGMA user_version=2",
                        "CREATE TABLE accounts(id INTEGER PRIMARY KEY AUTOINCREMENT,uuid TEXT UNIQUE,name TEXT,name_key TEXT,"
                                + "password_hash TEXT,created_ms,last_auth_ms,reset_digest,reset_expires_ms,registered_ip,last_ip,auth_count)",
                        "INSERT INTO accounts(uuid,name,name_key,password_hash) VALUES('" + ID + "','Alex','alex','"
                                + argon(19456,2,32) + "')");
                break;
            case "easyauth":
                sql(copy, "CREATE TABLE easyauth(id INTEGER PRIMARY KEY AUTOINCREMENT,username TEXT UNIQUE,username_lower TEXT,"
                                + "uuid TEXT,last_ip TEXT,online_account TEXT,data TEXT)",
                        "INSERT INTO easyauth VALUES(NULL,'Alex','alex','" + ID + "','192.0.2.57','FALSE','" + EASY + "')");
                break;
            default: fail();
        }
        return copy;
    }

    @ParameterizedTest
    @ValueSource(strings={"simpleauth-offline","openlogin-offline","librelogin","libreloginnext","authcore",
            "easyauth","directauth-offline","loongauth","mixauth-export","beaconauth-export"})
    void verifiesOriginalPasswordAndPreservesExactIdentityWithoutTransferringSessions(String mode) throws Exception {
        Path input = fixture(mode);
        byte[] original = Files.readAllBytes(input);
        try (Accounts db = new Accounts(dir)) {
            byte[] before = Files.readAllBytes(dir.resolve("players.db"));
            assertTrue(db.migrate(true, mode).startsWith("No changes"));
            String result = db.migrate(false, mode);
            assertTrue(result.contains("eligible=1"), result);
            assertArrayEquals(original, Files.readAllBytes(input));
            assertArrayEquals(before, Files.readAllBytes(dir.resolve("players.db")));
            assertTrue(db.migrate(true, mode).startsWith("Imported"));
            assertArrayEquals(original, Files.readAllBytes(input));
            assertEquals(ID, db.find("alex"));
            assertTrue(db.info(ID).startsWith("Alex "));
            assertNull(db.factor(ID, "email"));
            assertNull(db.factor(ID, "totp"));
            assertFalse(db.verify(ID, "different"));
            assertTrue(db.verify(ID, PASS));
            assertTrue(db.migrate(false, mode).contains("existing=1"));
            try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + dir.resolve("players.db"));
                 Statement st = c.createStatement();
                 ResultSet rows = st.executeQuery("SELECT password_hash,ip_history FROM players")) {
                assertTrue(rows.next());
                assertTrue(rows.getString(1).startsWith("pbkdf2$600000$"));
                assertFalse(rows.getString(2).contains("192.0.2.57"));
            }
        }
        try (Gate gate = new Gate(dir)) {
            Gate.Session session = gate.connect(ID, "Alex", "192.0.2.57");
            gate.console("status").get();
            session.tick(ignored -> {}, reason -> fail());
            assertTrue(session.locked());
            session.command("login " + PASS, false);
            gate.console("status").get();
            session.tick(ignored -> {}, reason -> fail());
            assertFalse(session.locked());
        }
    }

    private void blocked(Accounts db, String mode) throws Exception {
        String report = db.migrate(false, mode);
        assertTrue(report.contains("apply=blocked"), report);
        assertFalse(report.contains("private-marker") || report.contains("$2") || report.contains("$argon2") || report.contains("192.0.2.57")
                || report.contains("Alex") || report.contains(ID.toString()));
        assertTrue(db.migrate(true, mode).startsWith("No changes"));
        assertFalse(db.exists(ID));
    }

    @Test void linkedOrRestrictedIdentitiesNeverBecomePasswordOnlyAccounts() throws Exception {
        try (Accounts db = new Accounts(dir)) {
            sql(fixture("authcore"), "UPDATE users SET authSecret='private-marker',lockUntilMs=42");
            blocked(db,"authcore");
            sql(fixture("librelogin"), "UPDATE librepremium_data SET premium_uuid='private-marker'");
            blocked(db,"librelogin");
            sql(fixture("libreloginnext"), "UPDATE librepremium_data SET discord_id='private-marker', recovery_codes='private-marker'");
            blocked(db,"libreloginnext");
            sql(fixture("simpleauth-offline"), "UPDATE players SET uuid='" + UUID.randomUUID() + "'");
            blocked(db,"simpleauth-offline");
            sql(fixture("directauth-offline"), "UPDATE users SET isPremium=1");
            blocked(db,"directauth-offline");
            sql(fixture("openlogin-offline"), "UPDATE openlogin SET name='different'");
            blocked(db,"openlogin-offline");
        }
    }

    @Test void unknownOrAmbiguousJsonAndOtherFactorsBlockAnEasyAuthBatch() throws Exception {
        Path input = fixture("easyauth");
        try (Accounts db = new Accounts(dir)) {
            for (String change : new String[]{"\"otp_enabled\":true", "\"passkeys\":[\"private-marker\"]",
                    "\"otp_secret\":\"private-marker\"", "\"forced_uuid\":\"private-marker\"",
                    "\"new_credential\":\"private-marker\"", "\"password\":\"second\"", "\"data_version\":2"}) {
                sql(input, "UPDATE easyauth SET data='{" + change + "," + EASY.substring(1) + "'");
                blocked(db,"easyauth");
            }
            sql(input, "UPDATE easyauth SET data='invalid'");
            blocked(db,"easyauth");
            sql(input, "ALTER TABLE easyauth ADD COLUMN unknownFactor");
            assertThrows(IOException.class, () -> db.migrate(false,"easyauth"));
        }
    }

    @Test void companionIsMandatoryAndBoundToPreviewBytesAndSpelling() throws Exception {
        Path input = fixture("directauth-offline");
        Path map = input.resolveSibling("directauth-names.csv");
        try (Accounts db = new Accounts(dir)) {
            sql(input,"UPDATE users SET passwordHash='" + direct(10000) + "'");
            assertTrue(db.migrate(false,"directauth-offline").contains("eligible=1"));
            Files.write(map, Arrays.asList("uuid,username", ID.toString().toUpperCase(Locale.ROOT) + ",Alex"));
            assertTrue(db.migrate(true,"directauth-offline").startsWith("No changes"));
            Files.write(map, Arrays.asList("uuid,username", ID + ",alex"));
            assertThrows(IOException.class, () -> db.migrate(false,"directauth-offline"));
            Files.write(map, Arrays.asList("uuid,username", ID + ",Alex", ID + ",Alex"));
            assertThrows(IOException.class, () -> db.migrate(false,"directauth-offline"));
            Files.write(map, Arrays.asList("uuid,username", ID + ",Alex"));
            assertTrue(db.migrate(false,"directauth-offline").contains("eligible=1"));
            assertTrue(db.migrate(true,"directauth-offline").startsWith("Imported"));
            assertTrue(db.verify(ID, PASS));
            Files.delete(map);
            assertThrows(IOException.class, () -> db.migrate(false,"directauth-offline"));
        }
    }

    @ParameterizedTest
    @ValueSource(strings={"librelogin","libreloginnext","authcore"})
    void readsOnlyTheDocumentedArgonProfileAndUpgradesOnLogin(String mode) throws Exception {
        Path copy = fixture(mode);
        String hash = argon(16384,2,32);
        if ("authcore".equals(mode)) {
            sql(copy, "UPDATE users SET passwordEncryption='argon2',password='" + argon(65536,3,16) + "'");
        } else if ("libreloginnext".equals(mode)) {
            sql(copy, "UPDATE librepremium_data SET algo='Argon-2ID',hashed_password='" + hash + "'");
        } else {
            String[] parts = hash.split("\\$");
            sql(copy, "UPDATE librepremium_data SET algo='Argon-2ID',salt='" + parts[4]
                    + "==',hashed_password='19,2,16384$" + parts[5] + "='");
        }
        try (Accounts db = new Accounts(dir)) {
            String preview = db.migrate(false, mode);
            assertTrue(preview.contains("eligible=1"), preview);
            assertTrue(db.migrate(true, mode).startsWith("Imported"));
            assertFalse(db.verify(ID, "incorrect"));
            assertTrue(db.verify(ID, PASS));
            assertTrue(db.verify(ID, PASS));
        }
    }

    @Test void rejectsPendingResetsAndUnrecognizedArgonProfilesWithoutComputingThem() throws Exception {
        Path file = fixture("loongauth");
        try (Accounts db = new Accounts(dir)) {
            sql(file, "UPDATE accounts SET reset_digest='private-marker'");
            blocked(db, "loongauth");
            sql(file, "UPDATE accounts SET reset_digest=NULL, password_hash=replace(password_hash,'19456','999999999')");
            blocked(db, "loongauth");
            sql(file, "PRAGMA application_id=0");
            assertThrows(IOException.class, () -> db.migrate(false, "loongauth"));
        }
    }

    private static String exportHeader(String mode) {
        return "mixauth-export".equals(mode)
                ? "\"uuid\",\"username\",\"login_mode\",\"blocked\",\"aliased\",\"password_hash\""
                : "uuid,username,login_key,password_hash";
    }

    private static String exportRow(String mode, String player) {
        String uuid = OfflineNames.id(player);
        if ("mixauth-export".equals(mode))
            return "\"" + uuid + "\",\"" + player + "\",\"OFFLINE\",\"0\",\"0\",\"" + COST12 + "\"";
        return uuid + "," + player + "," + player.toLowerCase(Locale.ROOT) + ",\"" + argon(19456,2,32) + "\"";
    }

    @ParameterizedTest
    @ValueSource(strings={"mixauth-export","beaconauth-export"})
    void exportsRequireAnExactUnchangedBatchAndRollBackTheSecondInsert(String mode) throws Exception {
        Path file = fixture(mode);
        String header = exportHeader(mode), a = exportRow(mode,"Alex"), b = exportRow(mode,"Steve");
        try (Accounts db = new Accounts(dir)) {
            for (String wrong : new String[]{b.replace(OfflineNames.id("Steve"),UUID.randomUUID().toString()),
                    b.replace("Steve","steve"), b + ",private-marker", a, exportRow(mode, "ALEX"),
                    b.replace("OFFLINE","ONLINE").replace(",steve,",",different,"),
                    b.replace("$2a$12$","$2a$10$").replace("m=19456","m=16384")}) {
                Files.write(file, Arrays.asList(header,a,wrong));
                blocked(db,mode);
            }
            Files.write(file, Arrays.asList(header,a));
            assertTrue(db.migrate(false,mode).contains("eligible=1"));
            Files.write(file, Arrays.asList(header,a,b));
            assertTrue(db.migrate(true,mode).startsWith("No changes"));
            sql(dir.resolve("players.db"), "CREATE TRIGGER stop_import BEFORE INSERT ON players WHEN new.username='Steve' "
                    + "BEGIN SELECT RAISE(ABORT, 'fixture'); END");
            assertTrue(db.migrate(false,mode).contains("eligible=2"));
            assertThrows(SQLException.class, () -> db.migrate(true,mode));
            assertFalse(db.hasName("Alex"));
            assertFalse(db.hasName("Steve"));
        }
    }

    @Test @EnabledForJreRange(min=JRE.JAVA_17)
    void mixAuthH2ToolQuotesFieldsAndNeverFiltersUnresolvedRows() throws Exception {
        Path output = Files.createDirectory(dir.resolve("import")).resolve("mixauth.csv");
        Path script = Paths.get(System.getProperty("qlogin.mixauth.sql"));
        String sql = new String(Files.readAllBytes(script), StandardCharsets.UTF_8)
                .replace("'mixauth.csv'", "'" + output.toAbsolutePath().toString().replace("'","''") + "'");
        Class.forName("org.h2.Driver");
        try (Connection db = DriverManager.getConnection("jdbc:h2:mem:");
             Statement st = db.createStatement(); Accounts target = new Accounts(dir)) {
            st.execute("CREATE TABLE offline_users(player_uuid VARCHAR PRIMARY KEY, password_hash VARCHAR NOT NULL)");
            st.execute("CREATE TABLE known_players(player_uuid VARCHAR PRIMARY KEY, username VARCHAR_IGNORECASE, login_mode VARCHAR)");
            st.execute("CREATE TABLE offline_login_blocks(player_uuid VARCHAR PRIMARY KEY)");
            st.execute("CREATE TABLE offline_client_aliases(canonical_offline_uuid VARCHAR,client_uuid VARCHAR)");
            st.execute("INSERT INTO offline_users VALUES('" + ID + "','" + COST12 + "')");
            for (String change : new String[]{"INSERT INTO offline_login_blocks VALUES('" + ID + "')",
                    "INSERT INTO known_players VALUES('" + ID + "','Alex','OFFLINE')",
                    "DELETE FROM offline_login_blocks; INSERT INTO offline_client_aliases VALUES('" + ID + "','other')",
                    "UPDATE offline_client_aliases SET client_uuid='" + ID + "',canonical_offline_uuid='other'",
                    "DELETE FROM offline_client_aliases; UPDATE known_players SET login_mode='ONLINE'"}) {
                st.execute(change);
                st.execute(sql);
                blocked(target, "mixauth-export");
                Files.delete(output);
            }
            st.execute("UPDATE known_players SET login_mode='OFFLINE'");
            st.execute(sql);
            assertEquals(Arrays.asList(exportHeader("mixauth-export"), exportRow("mixauth-export","Alex")),
                    Files.readAllLines(output));
            assertTrue(target.migrate(false,"mixauth-export").contains("eligible=1"));
            assertTrue(target.migrate(true,"mixauth-export").startsWith("Imported"));
            assertTrue(target.verify(ID,PASS));
        }
    }

    @Test void mixedRowsAndRollbackNeverLeaveAPartialImport() throws Exception {
        Path file = fixture("openlogin-offline");
        try (Accounts db = new Accounts(dir)) {
            sql(file,"INSERT INTO openlogin SELECT 'alex','ALEX',password,address,1,1 FROM openlogin");
            blocked(db,"openlogin-offline");
            sql(file,"UPDATE openlogin SET name='steve',realname='Steve',password='unknown' WHERE rowid=2");
            blocked(db,"openlogin-offline");
            sql(file,"UPDATE openlogin SET password='" + COST10 + "' WHERE rowid=2");
            sql(dir.resolve("players.db"), "CREATE TRIGGER abort_second BEFORE INSERT ON players WHEN new.username='Steve' "
                    + "BEGIN SELECT RAISE(ABORT, 'fixture'); END");
            assertTrue(db.migrate(false,"openlogin-offline").contains("eligible=2"));
            assertThrows(SQLException.class, () -> db.migrate(true,"openlogin-offline"));
            assertFalse(db.hasName("Alex"));
            assertFalse(db.hasName("Steve"));
        }
    }
}
