package epochcraft.cn.qlogin;

import epochcraft.cn.qlogin.api.Identity;
import epochcraft.cn.qlogin.api.LoginEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class FeaturesTest {
    @TempDir Path directory;
    final UUID id = UUID.randomUUID();
    final AtomicLong clock = new AtomicLong();
    final List<String> messages = new ArrayList<>(), kicks = new ArrayList<>(), screens = new ArrayList<>();
    final List<LoginEvent> events = new ArrayList<>();
    final BlockingQueue<String> deliveries = new LinkedBlockingQueue<>();
    final String address = "alex@example.org";
    final String ip = "192.0.2.15";
    final String secret = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";
    Gate.Session session;

    private String console(Gate gate, String command) throws Exception {
        return gate.console(command).get(30, TimeUnit.SECONDS);
    }

    private void settings(String json) throws Exception {
        Files.write(directory.resolve("loginmod.json"), json.getBytes(StandardCharsets.UTF_8));
    }

    private Gate start() throws Exception {
        Gate gate = new Gate(directory, clock::get, (cfg, to, body) -> {
            assertEquals(address, to);
            deliveries.offer(body.replaceAll(".*?([0-9]{8}).*", "$1"));
        });
        Thread host = Thread.currentThread();
        gate.onLogin(event -> {
            assertSame(host, Thread.currentThread());
            assertTrue(gate.isAuthenticated(event.getPlayerId()));
            events.add(event);
        });
        session = gate.connect(id, "Alex", ip);
        drain(gate);
        return gate;
    }

    private void drain(Gate gate) throws Exception {
        console(gate, "status");
        session.tick(messages::add, kicks::add, (a,b,c) -> screens.add(a + " " + b + " " + c));
    }

    private void command(Gate gate, String raw) throws Exception {
        assertTrue(session.command(raw, true));
        drain(gate);
    }

    @Test void menuAndCompletionsUseCurrentConnectionAndNeverListArguments() throws Exception {
        try (Gate gate = start()) {
            String[] root = {""};
            for (String label : new String[]{"account","qlogin","loginmod","qlogin:account","qlogin:login"}) {
                assertTrue(session.complete(label, root, true).isEmpty());
                command(gate, "/" + label + " status");
                assertTrue(session.locked());
            }
            command(gate, "reG CaseSensitive CaseSensitive");
            assertFalse(session.locked());
            assertTrue(session.complete("account", root, false).contains("totp"));
            assertFalse(session.complete("account", root, true).contains("email"));
            assertEquals(Collections.singletonList("setup"), session.complete("account", new String[]{"totp",""}, false));
            assertTrue(session.complete("qlogin", root, false).isEmpty());
            assertTrue(session.complete("loginmod", root, true).contains("doctor"));
            assertTrue(session.complete("qlogin", new String[]{"info",""}, true).isEmpty());
            assertTrue(session.complete("qlogin", new String[]{"migrate",""}, true).isEmpty());
            assertTrue(session.complete("account", new String[]{"password",""}, true).isEmpty());
            assertTrue(session.complete("account", new String[]{"totp","setup",""}, true).isEmpty());
            assertTrue(Gate.consoleCompletions(root).contains("reset"));
            assertEquals(Collections.singletonList("preview"), Gate.consoleCompletions(new String[]{"migrate","pr"}));
            command(gate, "account");
            assertTrue(messages.get(messages.size()-1).contains("totp setup"));
            assertFalse(messages.get(messages.size()-1).contains("email bind"));
            command(gate, "qlogin help");
            assertFalse(messages.get(messages.size()-1).contains("reset"));
            assertTrue(console(gate, "help").contains("migrate"));
            command(gate, "/qlogin:ACCOUNT PaSsWoRd CaseSensitive Another-Value");
            assertTrue(messages.contains("Password changed successfully"));
            assertFalse(messages.toString().contains("CaseSensitive"));
            assertFalse(messages.toString().contains("Another-Value"));
            assertTrue(session.command("account logout", true));
            assertTrue(session.locked());
            assertTrue(session.complete("account", root, true).isEmpty());
            command(gate, "/qlogin:login Another-Value");
            assertTrue(session.locked());
            command(gate, "/log Another-Value");
            assertFalse(session.locked());
            command(gate, "/cpw Another-Value Other-Value");
            command(gate, "/changepw Other-Value Third-Value");
            assertEquals(1, messages.stream().filter(s -> s.contains("existing command still works")).count());
            command(gate, "/logout");
            command(gate, "/l Third-Value");
            assertFalse(session.locked());
        }
    }

    @Test void groupedTotpCannotExposeTheAdminMenuDuringAChallenge() throws Exception {
        try (Gate gate = start()) {
            command(gate, "reg example-pass example-pass");
            command(gate, "account totp setup example-pass");
            String line = messages.get(messages.size()-1);
            String seed = line.substring(line.length()-32);
            assertTrue(session.complete("account", new String[]{"totp",""}, false).contains("confirm"));
            long step = System.currentTimeMillis() / 30000L;
            command(gate, "account totp confirm " + Totp.code(seed, step));
            assertEquals(Collections.singletonList("disable"), session.complete("account", new String[]{"totp",""}, true));
            command(gate, "account logout");
            command(gate, "l example-pass");
            assertTrue(session.locked());
            assertTrue(session.complete("qlogin", new String[]{""}, true).isEmpty());
            command(gate, "/account totp disable example-pass " + Totp.code(seed, step + 1));
            assertTrue(session.locked());
            command(gate, "/login " + Totp.code(seed, step + 1));
            assertFalse(session.locked());
            command(gate, "/account totp disable example-pass " + Totp.code(seed, step + 1));
            assertTrue(session.complete("account", new String[]{"totp",""}, false).contains("disable"));
        }
    }

    @Test void groupedRemovalRequiresPasswordAndCurrentCode() throws Exception {
        try (Accounts accounts = new Accounts(directory)) {
            accounts.register(id, "Alex", "example-pass", ip);
            accounts.setFactor(id, "totp", secret, -1);
        }
        try (Gate gate = start()) {
            long step = System.currentTimeMillis()/30000L;
            command(gate, "login example-pass");
            command(gate, "l " + Totp.code(secret, step));
            String code = Totp.code(secret, step + 1);
            command(gate, "/account totp disable incorrect " + code);
            assertTrue(session.complete("account", new String[]{"totp",""}, false).contains("disable"));
            command(gate, "/account totp disable example-pass " + code);
            assertTrue(session.complete("account", new String[]{"totp",""}, false).contains("setup"));
        }
    }

    @Test void groupedEmailVerifiesOnTheRequestingConnectionOnly() throws Exception {
        settings("{\"email_enabled\":true,\"smtp_host\":\"smtp.example.org\",\"smtp_username\":\"test\"," +
                "\"smtp_from\":\"noreply@example.org\",\"email_cooldown_seconds\":1}");
        try (Gate gate = start()) {
            command(gate, "reg example-pass example-pass");
            command(gate, "account email bind " + address + " example-pass");
            String code = receive(gate);
            assertTrue(session.complete("account", new String[]{"email",""}, false).contains("verify"));
            Gate.Session requester = session;
            session = gate.connect(id, "Alex", ip);
            command(gate, "login example-pass");
            command(gate, "account email verify " + code);
            assertFalse(session.complete("account", new String[]{"email",""}, false).contains("unbind"));
            Gate.Session other = session;
            session = requester;
            command(gate, "account email verify " + code);
            assertTrue(other.locked());
            assertTrue(session.complete("account", new String[]{"email",""}, false).contains("unbind"));
            command(gate, "account email unbind example-pass");
            assertFalse(session.complete("account", new String[]{"email",""}, false).contains("unbind"));
            assertFalse(messages.toString().contains(address));
            assertFalse(messages.toString().contains(code));
        }
    }

    @Test void aReloadDiscardsOutstandingEnrollmentButKeepsTheSignedInAccount() throws Exception {
        settings("{\"email_enabled\":true,\"smtp_host\":\"smtp.example.org\",\"smtp_username\":\"test\"," +
                "\"smtp_from\":\"noreply@example.org\",\"email_cooldown_seconds\":1}");
        try (Gate gate = start()) {
            command(gate, "reg example-pass example-pass");
            command(gate, "account totp setup example-pass");
            command(gate, "account email bind " + address + " example-pass");
            String code = receive(gate);
            String[] totp = {"totp", ""}, mail = {"email", ""};
            assertTrue(session.complete("account", totp, false).contains("confirm"));
            assertTrue(session.complete("account", mail, false).contains("verify"));
            assertEquals("Configuration reloaded", console(gate, "reload"));
            assertFalse(session.locked());
            assertFalse(session.complete("account", totp, false).contains("confirm"));
            assertFalse(session.complete("account", mail, false).contains("verify"));
            command(gate, "account email verify " + code);
            assertFalse(session.complete("account", mail, false).contains("unbind"));
            command(gate, "account totp setup example-pass");
            assertTrue(session.complete("account", totp, false).contains("confirm"));
        }
    }

    @Test void logoutDuringEnrollmentSuppressesLateSetupAndKeepsThePlayerLocked() throws Exception {
        CountDownLatch entered = new CountDownLatch(1), resume = new CountDownLatch(1);
        AtomicBoolean pause = new AtomicBoolean();
        Thread host = Thread.currentThread();
        try (Gate gate = new Gate(directory, () -> {
            if (Thread.currentThread() != host && pause.compareAndSet(true, false)) {
                entered.countDown();
                try {
                    if (!resume.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("No host response");
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(error);
                }
            }
            return clock.get();
        })) {
            session = gate.connect(id, "Alex", ip);
            drain(gate);
            command(gate, "reg example-pass example-pass");
            messages.clear();
            pause.set(true);
            try {
                assertTrue(session.command("account totp setup example-pass", false));
                assertTrue(entered.await(10, TimeUnit.SECONDS));
                assertTrue(session.command("account logout", false));
                assertTrue(session.locked());
            } finally {
                resume.countDown();
            }
            drain(gate);
            assertEquals(2, messages.size(), "Only the logout and sign-in prompt should be delivered");
            assertTrue(session.locked());
            command(gate, "login example-pass");
            assertFalse(session.locked());
            assertFalse(session.complete("account", new String[]{"totp",""}, false).contains("confirm"));
        }
    }

    @Test void loginScreenTicksAndEventFiresExactlyOnce() throws Exception {
        try (Gate gate = start()) {
            assertEquals(1, screens.size());
            assertTrue(screens.get(0).contains("60 s"));
            drain(gate);
            assertEquals(1, screens.size());
            clock.addAndGet(TimeUnit.SECONDS.toNanos(51));
            drain(gate);
            assertTrue(screens.get(1).contains("9 s"));
            command(gate, "/reg example-pass example-pass");
            assertEquals(LoginEvent.Method.REGISTRATION, events.get(0).getMethod());
            assertTrue(screens.get(2).contains("Signed in"));
            drain(gate);
            assertEquals(1, events.size());
            assertFalse(session.command("/help", false));
            command(gate, "/logout");
            assertTrue(session.locked());
            assertTrue(screens.get(3).contains("60 s"));
            assertFalse(gate.isAuthenticated(id));
        }
    }

    @Test void customLanguageFallsBackAndReloadIsAtomic() throws Exception {
        try (Gate gate = start()) {
            Path lang = directory.resolve("lang/custom.json");
            Files.write(lang, "{\"command.blocked\":\"Example\"}".getBytes(StandardCharsets.UTF_8));
            settings("{\"language\":\"custom\"}");
            assertEquals("Configuration reloaded", console(gate, "reload"));
            command(gate, "qlogin status");
            assertTrue(messages.contains("Example"));
            Files.write(lang, "{\"command.blocked\":\"%99999999s\"}".getBytes(StandardCharsets.UTF_8));
            assertEquals("Failed to reload configuration", console(gate, "reload"));
            messages.clear();
            command(gate, "help");
            assertEquals(Collections.singletonList("Example"), messages);
        }
    }

    @Test void verifiedIdentityMustBeAssertedAndExplicitlyEnabled() throws Exception {
        try (Gate gate = start()) {
            session.close();
            session = gate.connect(id, "Alex", ip, Identity.ONLINE_MODE);
            drain(gate);
            assertTrue(session.locked());
            settings("{\"premium_auto_login\":true,\"floodgate_auto_login\":true}");
            console(gate, "reload");
            for (Identity provider : Identity.values()) {
                session.close();
                session = gate.connect(id, "Alex", ip, provider);
                drain(gate);
                assertEquals(provider == Identity.GEYSER || provider == Identity.UNVERIFIED, session.locked());
            }
            assertEquals(2, events.size());
            assertEquals(LoginEvent.Method.ONLINE_MODE, events.get(0).getMethod());
            assertEquals(LoginEvent.Method.FLOODGATE, events.get(1).getMethod());
            settings("{\"require_verified_identity\":true}");
            console(gate, "reload");
            session.close();
            session = gate.connect(id, "Alex", ip);
            drain(gate);
            assertTrue(session.locked());
            assertEquals(1, kicks.size());
        }
    }

    @Test void secondFactorIsMandatoryEvenForVerifiedAccountsAndCannotBeReused() throws Exception {
        assertEquals("287082", Totp.code(secret, 1));
        assertEquals("081804", Totp.code(secret, 37037036L));
        try (Accounts accounts = new Accounts(directory)) {
            accounts.register(id, "Alex", "example-pass", ip);
            accounts.setFactor(id, "totp", secret, -1);
        }
        settings("{\"premium_auto_login\":true,\"totp_enrollment\":false}");
        try (Gate gate = start()) {
            command(gate, "/login example-pass");
            assertTrue(session.locked());
            assertTrue(events.isEmpty());
            assertTrue(screens.get(screens.size() - 1).contains("Two-step"));
            command(gate, "qlogin reload");
            command(gate, "help");
            assertTrue(session.locked());
            String code = Totp.code(secret, System.currentTimeMillis() / 30000L);
            command(gate, "login " + code);
            assertFalse(session.locked());
            assertTrue(events.get(0).hasSecondFactor());
            session.close();
            session = gate.connect(id, "Alex", ip, Identity.ONLINE_MODE);
            drain(gate);
            assertTrue(session.locked());
            command(gate, "l " + code);
            assertTrue(session.locked());
            assertEquals(1, events.size());
            assertTrue(console(gate, "clear2fa Alex").contains("Alex"));
            drain(gate);
            assertTrue(session.locked());
            assertEquals(1, kicks.size());
        }
    }

    @Test void enrollmentNeedsPasswordAndConfirmationAndPersistsEncrypted() throws Exception {
        try (Gate gate = start()) {
            command(gate, "reg example-pass example-pass");
            command(gate, "account totp wrong");
            assertFalse(messages.get(messages.size() - 1).contains("key"));
            command(gate, "account totp example-pass");
            String line = messages.get(messages.size() - 1);
            String key = line.substring(line.length() - 32);
            assertTrue(key.matches("[A-Z2-7]{32}"));
            String code = Totp.code(key, System.currentTimeMillis() / 30000L);
            command(gate, "account confirm " + code);
            assertTrue(messages.get(messages.size() - 1).contains("enabled"));
            assertFalse(new String(Files.readAllBytes(directory.resolve("players.db")), StandardCharsets.ISO_8859_1).contains(key));
            command(gate, "logout");
            command(gate, "login example-pass");
            assertTrue(session.locked());
            command(gate, "login " + code);
            assertTrue(session.locked());
        }
        Files.move(directory.resolve("qlogin.key"), directory.resolve("saved.key"));
        assertThrows(java.sql.SQLException.class, () -> new Accounts(directory));
    }

    private String receive(Gate gate) throws Exception {
        String code = deliveries.poll(10, TimeUnit.SECONDS);
        assertNotNull(code);
        assertTrue(code.matches("[0-9]{8}"));
        for (int i = 0; i < 100; i++) {
            drain(gate);
            if (messages.stream().anyMatch(m -> m.contains("inbox"))) return code;
            Thread.sleep(5);
        }
        fail("Mail worker did not return");
        return null;
    }

    @Test void verifiedEmailCanRecoverOnlyOnceAndDoesNotSignIn() throws Exception {
        settings("{\"email_enabled\":true,\"smtp_host\":\"smtp.example.org\",\"smtp_username\":\"test\"," +
                "\"smtp_from\":\"noreply@example.org\",\"email_cooldown_seconds\":1}");
        try (Gate gate = start()) {
            command(gate, "reg example-pass example-pass");
            command(gate, "account email " + address + " example-pass");
            String bind = receive(gate);
            command(gate, "account verify " + bind);
            assertTrue(messages.get(messages.size() - 1).contains("linked"));
            assertFalse(new String(Files.readAllBytes(directory.resolve("players.db")), StandardCharsets.ISO_8859_1).contains(address));
            command(gate, "logout");
            command(gate, "recover");
            assertTrue(deliveries.isEmpty());
            messages.clear();
            clock.addAndGet(TimeUnit.SECONDS.toNanos(2));
            command(gate, "recover");
            String reset = receive(gate);
            command(gate, "recover " + reset + " password2 password2");
            assertTrue(session.locked());
            command(gate, "recover " + reset + " password3 password3");
            command(gate, "login password3");
            assertTrue(session.locked());
            command(gate, "login password2");
            assertFalse(session.locked());
        }
    }

    @Test void disconnectedAndTimedOutConnectionsNeverPublishLateLogins() throws Exception {
        try (Gate gate = start()) {
            session.command("reg example-pass example-pass", false);
            console(gate, "status");
            clock.addAndGet(TimeUnit.SECONDS.toNanos(61));
            drain(gate);
            assertTrue(events.isEmpty());
            assertTrue(session.locked());
            session = gate.connect(id, "Alex", ip);
            session.command("login example-pass", false);
            console(gate, "status");
            session.close();
            drain(gate);
            assertTrue(events.isEmpty());
            assertFalse(gate.isAuthenticated(id));
        }
    }

    @Test void missingTableCannotFallBackToUnregistered() throws Exception {
        try (Gate gate = start()) {
            session.close();
            try (Connection db = DriverManager.getConnection("jdbc:sqlite:" + directory.resolve("players.db"));
                 Statement st = db.createStatement()) {
                st.execute("DROP TABLE players");
            }
            session = gate.connect(id, "Alex", ip);
            drain(gate);
            assertEquals(1, kicks.size());
            assertTrue(session.locked());
            assertTrue(session.command("reg example-pass example-pass", false));
        }
    }
}
