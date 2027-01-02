package epochcraft.cn.qlogin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class DiagnosticsTest {
    @TempDir Path directory;
    private final UUID id = UUID.randomUUID();
    private final String ip = "192.0.2.37";

    @Test void preservesOldSettingsTranslationsAndReferencesWhileValidatingFutureVersions() throws Exception {
        Path config = directory.resolve("loginmod.json");
        Path reference = directory.resolve("CONFIG-1.2.md");
        Path locale = Files.createDirectory(directory.resolve("lang")).resolve("en_us.json");
        byte[] existing = "{\"admin.usage\":\"reset <player> <password>\",\"command.denied\":\"custom\"}"
                .getBytes(StandardCharsets.UTF_8);
        byte[] json = "{\"login_timeout_seconds\":91,\"custom\":93}".getBytes(StandardCharsets.UTF_8);
        Files.write(config, json);
        Files.write(reference, new byte[]{1,2});
        Files.write(locale, existing);
        Settings old = Settings.read(directory);
        assertTrue(old.legacyConfig);
        assertEquals(91, old.login_timeout_seconds);
        assertFalse(old.premium_auto_login);
        assertEquals("custom", old.text("command.denied"));
        assertFalse(old.text("admin.help").contains("<password>"));
        assertTrue(old.text("admin.reset_console").contains("without a password"));
        assertArrayEquals(json, Files.readAllBytes(config));
        assertArrayEquals(existing, Files.readAllBytes(locale));
        assertArrayEquals(new byte[]{1,2}, Files.readAllBytes(reference));
        assertTrue(Files.exists(directory.resolve("CONFIG-1.2.1.md")));
        String defaults = new String(Files.readAllBytes(directory.resolve("loginmod.defaults-1.2.1.json")),
                StandardCharsets.UTF_8);
        assertTrue(defaults.contains("\"config-version\": 1"));
        for (String value : Arrays.asList("2", "0", "-1", "true", "null", "\"1\"", "{}")) {
            byte[] unknown = ("{\"config-version\":" + value + "}").getBytes(StandardCharsets.UTF_8);
            Files.write(config, unknown);
            assertThrows(IOException.class, () -> Settings.read(directory));
            assertArrayEquals(unknown, Files.readAllBytes(config));
        }
    }

    @Test void statusRequiresCurrentAuthenticatedAdminAndNeverCreatesAKey() throws Exception {
        try (Gate gate = new Gate(directory)) {
            Gate.Session player = gate.connect(id, "Alex", ip);
            List<String> output = new ArrayList<>();
            assertTrue(player.command("qlogin doctor", true));
            gate.console("status").get(30, TimeUnit.SECONDS);
            player.tick(output::add, ignored -> fail());
            assertFalse(output.stream().anyMatch(s -> s.contains("db=")));
            assertTrue(player.command("reg sample-password sample-password", false));
            gate.console("status").get(30, TimeUnit.SECONDS);
            player.tick(output::add, ignored -> fail());
            assertFalse(player.locked());
            output.clear();
            player.command("/loginmod doctor", false);
            gate.console("status").get(30, TimeUnit.SECONDS);
            player.tick(output::add, ignored -> fail());
            assertEquals(Arrays.asList("Permission denied"), output);
            output.clear();
            player.command("/qlogin doctor", true);
            String result = gate.console("doctor").get(30, TimeUnit.SECONDS);
            player.tick(output::add, ignored -> fail());
            assertEquals(Arrays.asList(result), output);
            assertTrue(result.contains("db=readable key=unused config=1"));
            assertTrue(result.contains("proxy=external-unverified"));
            assertFalse(Files.exists(directory.resolve("qlogin.key")));
            assertFalse(gate.console("doctor extra").get().contains("db="));
            assertFalse(player.locked());
        }
    }

    @Test void readOnlyProbeUsesActualDiskKeyAndRedactsAllOutput() throws Exception {
        String seed = Totp.generate();
        try (Accounts db = new Accounts(directory)) {
            db.register(id, "Alex", "sample-password", ip);
            db.setFactor(id, "totp", seed, -1);
            db.setFactor(id, "email", "alex@example.org", -1);
        }
        Path key = directory.resolve("qlogin.key");
        Path database = directory.resolve("players.db");
        byte[] material = Files.readAllBytes(key);
        Files.write(directory.resolve("loginmod.json"),
                "{\"premium_auto_login\":true,\"smtp_username\":\"private-user\"}".getBytes(StandardCharsets.UTF_8));
        try (Gate gate = new Gate(directory)) {
            byte[] before = Files.readAllBytes(database);
            String report = gate.console("doctor").get();
            assertTrue(report.contains("key=sample-ok config=legacy"));
            assertTrue(report.contains("onlineAuto=true"));
            assertArrayEquals(material, Files.readAllBytes(key));
            Files.write(key, new byte[32]);
            String mismatch = gate.console("doctor").get();
            assertTrue(mismatch.contains("key=check-backup"));
            Files.delete(key);
            String missing = gate.console("doctor").get();
            assertTrue(missing.contains("key=missing-restore-backup"));
            assertFalse(Files.exists(key));
            assertArrayEquals(before, Files.readAllBytes(database));
            for (String field : Arrays.asList(seed, "Alex", "sample-password", ip, "alex@example.org",
                    "private-user", id.toString(), "pbkdf2$", "qlogin.key", directory.toString()))
                assertFalse((report + mismatch + missing).contains(field));
        }
    }
}
