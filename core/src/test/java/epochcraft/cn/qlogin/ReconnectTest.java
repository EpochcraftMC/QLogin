package epochcraft.cn.qlogin;

import epochcraft.cn.qlogin.api.Identity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** No connection may inherit a previous connection's sign-in or its pending factor. */
class ReconnectTest {
    @TempDir Path directory;
    private static final String ADDRESS = "192.0.2.1";
    private static final UUID ALEX = UUID.nameUUIDFromBytes("OfflinePlayer:Alex".getBytes(StandardCharsets.UTF_8));
    private static final UUID STEVE = UUID.nameUUIDFromBytes("OfflinePlayer:Steve".getBytes(StandardCharsets.UTF_8));

    private static void tick(Gate gate, Gate.Session session) throws Exception {
        gate.console("status").get(30, TimeUnit.SECONDS);
        session.tick(ignored -> {}, ignored -> {});
    }

    private static Gate.Session locked(Gate gate, UUID id, String name, String address, Identity source) throws Exception {
        Gate.Session session = gate.connect(id, name, address, source);
        assertTrue(session.locked());
        tick(gate, session);
        assertTrue(session.locked());
        assertTrue(session.command("/account status", true));
        assertTrue(session.command("/qlogin status", true));
        return session;
    }

    @Test void matchingOfflineUuidAddressAndAnotherActiveConnectionDoNotAuthorizeReconnect() throws Exception {
        AtomicInteger logins = new AtomicInteger();
        try (Gate gate = new Gate(directory)) {
            gate.onLogin(event -> logins.incrementAndGet());
            Gate.Session one = locked(gate, ALEX, "Alex", ADDRESS, Identity.UNVERIFIED);
            one.command("reg example-pass example-pass", false);
            tick(gate, one);
            assertFalse(one.locked());
            Gate.Session replacement = locked(gate, ALEX, "Alex", ADDRESS, Identity.UNVERIFIED);
            assertTrue(gate.isAuthenticated(ALEX), "The old connection is still active");
            assertTrue(replacement.locked());
            one.close();
            assertTrue(one.locked());
            tick(gate, replacement);
            assertTrue(replacement.locked());
            locked(gate, STEVE, "Steve", ADDRESS, Identity.UNVERIFIED).close();
            locked(gate, ALEX, "Alex", "192.0.2.2", Identity.UNVERIFIED).close();
            for (Identity identity : Identity.values())
                locked(gate, ALEX, "Alex", "unknown", identity).close();
            assertEquals(1, logins.get());
            replacement.command("l example-pass", false);
            tick(gate, replacement);
            assertFalse(replacement.locked());
            assertEquals(2, logins.get());
            replacement.command("logout", false);
            assertTrue(replacement.locked());
            replacement.close();
            locked(gate, ALEX, "Alex", ADDRESS, Identity.UNVERIFIED).close();
            assertEquals(2, logins.get());
        }
        try (Gate gate = new Gate(directory)) {
            locked(gate, ALEX, "Alex", ADDRESS, Identity.UNVERIFIED).close();
        }
    }

    @Test void lockChangeDeleteAndRestartLeaveNoReusableLogin() throws Exception {
        try (Gate gate = new Gate(directory)) {
            Gate.Session original = locked(gate, ALEX, "Alex", ADDRESS, Identity.UNVERIFIED);
            original.command("reg example-pass example-pass", false);
            tick(gate, original);
            original.command("changepw example-pass changed-example", false);
            tick(gate, original);
            gate.console("lock Alex").get(30, TimeUnit.SECONDS);
            assertTrue(original.locked());
            original.close();
            Gate.Session next = locked(gate, ALEX, "Alex", ADDRESS, Identity.UNVERIFIED);
            next.command("login changed-example", false);
            tick(gate, next);
            assertFalse(next.locked());
            gate.console("unregister Alex").get(30, TimeUnit.SECONDS);
            assertTrue(next.locked());
            locked(gate, ALEX, "Alex", ADDRESS, Identity.UNVERIFIED).close();
        }
    }

    @Test void partialAndCompleteSecondFactorNeverTransferAcrossIdentities() throws Exception {
        UUID id = UUID.randomUUID();
        String secret = Totp.generate();
        try (Accounts db = new Accounts(directory)) {
            db.register(id, "Alex", "example-pass", ADDRESS);
            db.setFactor(id, "totp", secret, -1);
        }
        Files.write(directory.resolve("loginmod.json"),
                "{\"premium_auto_login\":true,\"floodgate_auto_login\":true}".getBytes(StandardCharsets.UTF_8));
        try (Gate gate = new Gate(directory)) {
            AtomicInteger logins = new AtomicInteger();
            gate.onLogin(event -> logins.incrementAndGet());
            Gate.Session first = locked(gate, id, "Alex", ADDRESS, Identity.UNVERIFIED);
            first.command("login example-pass", false);
            tick(gate, first);
            assertTrue(first.locked());
            first.close();
            Gate.Session second = locked(gate, id, "Alex", ADDRESS, Identity.UNVERIFIED);
            second.command("login " + Totp.code(secret, System.currentTimeMillis() / 30000L), false);
            tick(gate, second);
            assertTrue(second.locked(), "The password step must be repeated");
            second.close();
            Gate.Session verified = locked(gate, id, "Alex", ADDRESS, Identity.ONLINE_MODE);
            verified.command("login " + Totp.code(secret, System.currentTimeMillis() / 30000L), false);
            tick(gate, verified);
            assertFalse(verified.locked());
            verified.close();
            for (Identity identity : Identity.values()) locked(gate, id, "Alex", ADDRESS, identity).close();
            assertEquals(1, logins.get());
            gate.console("clear2fa Alex").get(30, TimeUnit.SECONDS);
            locked(gate, id, "Alex", ADDRESS, Identity.UNVERIFIED).close();
        }
    }
}
