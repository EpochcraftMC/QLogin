package epochcraft.cn.qlogin;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class GateTest {
    @TempDir Path directory;
    private static final String IP = "192.0.2.8";
    private final UUID id = UUID.randomUUID();
    private final AtomicLong clock = new AtomicLong();
    private final List<String> messages = new ArrayList<>();
    private final List<String> kicks = new ArrayList<>();
    private Gate gate;
    private Gate.Session session;

    @BeforeEach
    void start() throws Exception {
        gate = new Gate(directory, clock::get);
        session = gate.connect(id, "TestPlayer", IP);
    }

    @AfterEach
    void stop() throws Exception {
        gate.close();
    }

    private String console(String command) throws Exception {
        return gate.console(command).get(30, TimeUnit.SECONDS);
    }

    private void tick() {
        session.tick(messages::add, kicks::add);
    }

    // The single worker processes status after all previously submitted operations.
    private void drain() throws Exception {
        console("status");
        tick();
    }

    private void register() throws Exception {
        drain();
        assertTrue(session.command("/reg example-pass example-pass", false));
        drain();
        assertFalse(session.locked());
    }

    private void assertRestricted() {
        assertTrue(session.locked());
        for (String line : Arrays.asList("help", "/say hello", "loginmod status", "/loginmod reload",
                "logout", "changepassword a b", "cpw", "loginextra", "other:login", "", "/")) {
            assertTrue(session.command(line, true), line);
        }
        assertTrue(session.locked());
    }

    @Test
    void acceptsTheFirstCommandEvenWhenAccountLookupIsStillQueued() throws Exception {
        assertTrue(session.command("/register immediate immediate", false));
        drain();
        assertFalse(session.locked());
        assertTrue(kicks.isEmpty());
    }

    @Test
    void restrictsEveryConnectionUntilAuthentication() throws Exception {
        for (String cmd : Arrays.asList("login", "log", "l", "register", "reg")) {
            assertTrue(Gate.allowed(cmd));
        }
        assertRestricted();
        drain();
        assertTrue(messages.stream().anyMatch(m -> m.contains("/register")));
        assertRestricted();
        register();
        assertFalse(session.command("/help", false));
        assertTrue(session.command("/logout", false));
        assertRestricted();
        session.close();
        assertRestricted();
        session = gate.connect(id, "TestPlayer", IP);
        drain();
        assertRestricted();
        assertTrue(session.command("/LOGIN example-pass", false));
        drain();
        assertFalse(session.locked());
        assertFalse(session.command("help", false));
        assertTrue(kicks.isEmpty());
    }

    @Test
    void requiresBothAuthenticationAndAdminRights() throws Exception {
        drain();
        assertTrue(session.command("loginmod status", true));
        drain();
        assertTrue(messages.contains("Log in before using other commands."));
        assertFalse(messages.stream().anyMatch(m -> m.contains("online")));
        register();
        assertTrue(session.command("loginmod reload", false));
        drain();
        assertTrue(messages.contains("Permission denied"));
        assertTrue(session.command("loginmod status", true));
        drain();
        assertTrue(messages.contains("QLogin: 1 authenticated, 1 online."));
    }

    @Test
    void enforcesRegistrationRulesAndPasswordChanges() throws Exception {
        drain();
        session.command("register abc abc", false);
        drain();
        assertTrue(session.locked());
        session.command("register test1 test2", false);
        drain();
        assertTrue(session.locked());
        register();
        session.command("/cpw example-pass replacement", false);
        drain();
        assertTrue(messages.contains("Password changed successfully"));
        session.command("logout", false);
        session.command("l example-pass", false);
        drain();
        assertTrue(session.locked());
        session.command("log replacement", false);
        drain();
        assertFalse(session.locked());
    }

    @Test
    void passwordResetAndUnregisterAffectAllSessionsOfThatAccount() throws Exception {
        register();
        Gate.Session second = gate.connect(id, "TestPlayer", IP);
        drain();
        assertTrue(second.locked());
        second.command("login example-pass", false);
        drain();
        assertTrue(second.locked(), "The host must tick this connection before it is unlocked");
        second.tick(messages::add, kicks::add);
        assertFalse(second.locked());
        assertTrue(console("resetpassword TestPlayer reset-pass").contains("without a password"));
        assertFalse(session.locked());
        assertTrue(console("resetpassword TestPlayer").contains("Pending"));
        char[] value = "replacement".toCharArray();
        PasswordReset.prepare(directory, "TestPlayer", PasswordReset.read(directory.resolve(PasswordReset.REQUEST)),
                value, value);
        assertTrue(console("reset TestPlayer").startsWith("Reset password"));
        assertTrue(session.locked());
        assertTrue(second.locked());
        tick();
        second.tick(messages::add, kicks::add);
        assertEquals(2, kicks.size());
        assertEquals("QLogin: 0 authenticated, 0 online.", console("status"));
        session = gate.connect(id, "TestPlayer", IP);
        session.command("login replacement", false);
        drain();
        assertFalse(session.locked());
        console("unregister TestPlayer");
        assertRestricted();
        tick();
        assertEquals(3, kicks.size());
        assertEquals("QLogin: 0 authenticated, 0 online.", console("status"));
    }

    @Test
    void timesOutOnceAndRestartsTheDeadlineAfterLogout() throws Exception {
        register();
        clock.set(TimeUnit.SECONDS.toNanos(120));
        tick();
        assertFalse(session.locked());
        session.command("logout", false);
        clock.addAndGet(TimeUnit.SECONDS.toNanos(59));
        tick();
        assertTrue(kicks.isEmpty());
        clock.addAndGet(TimeUnit.SECONDS.toNanos(1));
        tick();
        tick();
        assertEquals(1, kicks.size());
        assertTrue(kicks.get(0).contains("timed out"));
        assertRestricted();
    }

    @Test
    void limitsAttemptsAcrossReconnectsAndExpiresTheBan() throws Exception {
        register();
        Files.write(directory.resolve("loginmod.json"),
                "{\"max_login_attempts\":1,\"ban_duration_seconds\":10}".getBytes(StandardCharsets.UTF_8));
        assertEquals("Configuration reloaded", console("reload"));
        session.command("logout", false);
        session.command("login incorrect", false);
        drain();
        assertEquals(1, kicks.size());
        session = gate.connect(id, "TestPlayer", IP);
        drain();
        assertEquals(2, kicks.size());
        assertRestricted();
        clock.addAndGet(TimeUnit.SECONDS.toNanos(10));
        session = gate.connect(id, "TestPlayer", IP);
        drain();
        session.command("l example-pass", false);
        drain();
        assertFalse(session.locked());
    }

    @Test
    void reloadKeepsPreviousSettingsIfNewFileIsInvalid() throws Exception {
        Files.write(directory.resolve("loginmod.json"), "{".getBytes(StandardCharsets.UTF_8));
        assertEquals("Failed to reload configuration", console("reload"));
        assertEquals("QLogin: 0 authenticated, 1 online.", console("status"));
    }

    @Test
    void closesCleanlyAndReopensWithoutSharingSessionState() throws Exception {
        register();
        gate.close();
        assertRestricted();
        assertThrows(IllegalStateException.class, () -> gate.connect(id, "TestPlayer", IP));
        try (Gate reopened = new Gate(directory);
             Gate independent = new Gate(directory.resolve("other"))) {
            Gate.Session existing = reopened.connect(id, "TestPlayer", IP);
            Gate.Session other = independent.connect(id, "TestPlayer", IP);
            assertTrue(existing.locked());
            assertTrue(other.locked());
            assertTrue(reopened.console("info TestPlayer").get().contains(id.toString()));
            assertFalse(independent.console("info TestPlayer").get().contains(id.toString()));
        }
    }
}
