package epochcraft.cn.qlogin;

import epochcraft.cn.qlogin.api.Identity;
import epochcraft.cn.qlogin.api.LoginEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class ReconnectWindowTest {
    @TempDir Path dir;
    private final UUID id = UUID.randomUUID();
    private final AtomicLong time = new AtomicLong();
    private static final String IP = "192.0.2.4";
    private static final String ENABLED = "{\"reconnect_trusted_direct\":true,\"reconnect_grace_minutes\":2}";
    private final List<LoginEvent> logins = new ArrayList<>();
    private final List<String> output = new ArrayList<>();

    private VerifiedPeer online() throws Exception { return VerifiedPeer.online(id, InetAddress.getByName(IP)); }
    private VerifiedPeer bridge(String xuid) throws Exception {
        return VerifiedPeer.floodgate(id, InetAddress.getByName(IP), id, xuid, false);
    }

    private void configure(String json) throws IOException {
        Files.write(dir.resolve("loginmod.json"), json.getBytes(StandardCharsets.UTF_8));
    }

    private Gate start(String json) throws Exception {
        configure(json);
        Gate gate = new Gate(dir, time::get);
        gate.onLogin(logins::add);
        return gate;
    }

    private void flush(Gate gate, Gate.Session s) throws Exception {
        gate.console("status").get(30, TimeUnit.SECONDS);
        s.tick(output::add, output::add);
    }

    private Gate.Session join(Gate gate, VerifiedPeer proof) throws Exception {
        Gate.Session s = gate.connect(id, "Alex", IP, proof.source, proof);
        assertTrue(s.locked(), "A host tick must commit a login");
        flush(gate, s);
        return s;
    }

    private Gate.Session registered(Gate gate, VerifiedPeer proof) throws Exception {
        Gate.Session s = join(gate, proof);
        s.command("register fixture-pass fixture-pass", false);
        flush(gate, s);
        assertFalse(s.locked());
        return s;
    }

    @ParameterizedTest @ValueSource(booleans={true,false})
    void freshHostCheckRestoresExactlyOnceWithoutRenewingItself(boolean bedrock) throws Exception {
        try (Gate gate = start(ENABLED)) {
            VerifiedPeer peer = bedrock ? bridge("12345678") : online();
            Gate.Session s = registered(gate, peer);
            s.closeAfterTimeout();
            assertTrue(s.locked());
            s.close();
            time.addAndGet(TimeUnit.SECONDS.toNanos(119));
            Gate.Session next = join(gate, bedrock ? bridge("12345678") : online());
            assertFalse(next.locked());
            assertEquals(2, logins.size());
            assertEquals(LoginEvent.Method.RECONNECT, logins.get(1).getMethod());
            assertFalse(logins.get(1).hasSecondFactor());
            next.closeAfterTimeout();
            assertTrue(join(gate, peer).locked());
            assertFalse(output.toString().contains(IP));
            assertFalse(output.toString().contains("12345678"));
        }
    }

    @ParameterizedTest @ValueSource(strings={"{}", "{\"reconnect_grace_minutes\":1}",
            "{\"reconnect_grace_minutes\":0,\"reconnect_trusted_direct\":true}"})
    void noImplicitTrust(String json) throws Exception {
        try (Gate gate = start(json)) {
            registered(gate, online()).closeAfterTimeout();
            assertTrue(join(gate, online()).locked());
        }
    }

    @Test void settingTypeBoundsAndUnusableAddresses() throws Exception {
        for (String s : new String[]{"-1","6","1.5","\"2\"","null","true"}) {
            configure("{\"reconnect_grace_minutes\":" + s + "}");
            assertThrows(IOException.class, () -> Settings.read(dir));
        }
        configure("{\"reconnect_trusted_direct\":\"true\"}");
        assertThrows(IOException.class, () -> Settings.read(dir));
        assertNull(VerifiedPeer.online(id, null));
        assertNull(VerifiedPeer.online(id, InetAddress.getLoopbackAddress()));
        assertNull(VerifiedPeer.online(UUID.nameUUIDFromBytes(new byte[]{1}), InetAddress.getByName(IP)));
        assertNull(bridge(""));
    }

    @ParameterizedTest @ValueSource(strings={"close","logout","reload","lock Alex","reset Alex","clear2fa Alex",
            "unregister Alex","changed","expired","no-peer","bad-address","wrong-socket","unverified","other","name"})
    void normalDisconnectRevocationsAndIdentityChangesDiscardGrants(String action) throws Exception {
        try (Gate gate = start(ENABLED)) {
            Gate.Session first = registered(gate, online());
            if ("logout".equals(action)) first.command("logout", false);
            if ("changed".equals(action)) {
                first.command("cpw fixture-pass new-local-pass", false);
                flush(gate, first);
            }
            if ("close".equals(action)) first.close();
            first.closeAfterTimeout();
            switch (action) {
                case "expired": time.set(TimeUnit.MINUTES.toNanos(2)); break;
                case "no-peer": case "bad-address": case "wrong-socket": case "unverified": case "other": case "name":
                    VerifiedPeer proof = "no-peer".equals(action) ? null : "other".equals(action) ? bridge("112233")
                            : "wrong-socket".equals(action) ? VerifiedPeer.online(id, InetAddress.getByName("192.0.2.5")) : online();
                    Identity source = "unverified".equals(action) ? Identity.UNVERIFIED : proof == null ? Identity.ONLINE_MODE : proof.source;
                    Gate.Session mismatch = gate.connect(id, "name".equals(action) ? "alex" : "Alex",
                            "bad-address".equals(action) ? "unknown" : IP, source, proof);
                    flush(gate, mismatch);
                    assertTrue(mismatch.locked());
                    mismatch.close();
                    break;
                case "logout": case "close": case "changed": break;
                default: gate.console(action).get(30, TimeUnit.SECONDS);
            }
            assertTrue(join(gate, online()).locked(), action);
            assertEquals(1, logins.size());
        }
    }

    @Test void sameIpDoesNotTransferAcrossAccountsOrLinkedMappings() throws Exception {
        try (Gate gate = start(ENABLED)) {
            registered(gate, bridge("123")).closeAfterTimeout();
            UUID other = UUID.randomUUID();
            Gate.Session different = gate.connect(other, "Steve", IP, Identity.FLOODGATE,
                    VerifiedPeer.floodgate(other, InetAddress.getByName(IP), other, "124", false));
            flush(gate, different);
            assertTrue(different.locked());
            different.close();
            assertTrue(join(gate, bridge("124")).locked());
            assertFalse(bridge("123").same(VerifiedPeer.floodgate(id, InetAddress.getByName(IP), id, "123", true)));
        }
    }

    @Test void afterTheDeadlineEvenAnAlreadyQueuedLoginCannotCommit() throws Exception {
        try (Gate gate = start(ENABLED)) {
            registered(gate, online()).closeAfterTimeout();
            Gate.Session next = gate.connect(id, "Alex", IP, Identity.ONLINE_MODE, online());
            gate.console("status").get();
            output.clear();
            time.set(TimeUnit.MINUTES.toNanos(2));
            flush(gate, next);
            assertTrue(next.locked());
            assertFalse(output.toString().toLowerCase(java.util.Locale.ROOT).contains("login successful"));
            assertEquals(1, logins.size());
        }
    }

    @Test void overlappingJoinsAndRestartCannotReuseAnUncommittedLogin() throws Exception {
        try (Gate gate = start(ENABLED)) {
            registered(gate, online()).closeAfterTimeout();
            Gate.Session a = gate.connect(id, "Alex", IP, Identity.ONLINE_MODE, online());
            gate.console("status").get();
            Gate.Session b = gate.connect(id, "Alex", IP, Identity.ONLINE_MODE, online());
            flush(gate, a);
            flush(gate, b);
            assertTrue(a.locked() && b.locked());
            a.close();
            b.close();
            Gate.Session c = join(gate, online());
            c.command("login fixture-pass",false);
            flush(gate, c);
            assertFalse(c.locked());
            c.closeAfterTimeout();
        }
        try (Gate gate = start(ENABLED)) { assertTrue(join(gate, online()).locked()); }
    }

    @Test void expiryAtTheSecondFactorRevertsToPasswordWithoutWaitingForAnotherCommand() throws Exception {
        String secret = Totp.generate();
        try (Accounts db = new Accounts(dir)) {
            db.register(id, "Alex", "fixture-pass", IP);
            db.setFactor(id, "totp", secret, -1);
        }
        try (Gate gate = start("{\"reconnect_trusted_direct\":true,\"reconnect_grace_minutes\":1,"
                + "\"login_timeout_seconds\":180}")) {
            Gate.Session first = join(gate, online());
            first.command("login fixture-pass", false);
            flush(gate, first);
            first.command("login " + Totp.code(secret, System.currentTimeMillis()/30000L), false);
            flush(gate, first);
            assertFalse(first.locked());
            first.closeAfterTimeout();
            Gate.Session next = join(gate, online());
            assertTrue(next.locked());
            output.clear();
            time.set(TimeUnit.MINUTES.toNanos(1));
            flush(gate, next);
            assertTrue(output.toString().contains("/login <password>"));
            assertTrue(next.locked());
            assertEquals(1, logins.size());
        }
    }

    @Test void pendingTotpNeverIssuesAndResumptionAlwaysRequiresAFreshSecondFactor() throws Exception {
        String secret = Totp.generate();
        try (Accounts db = new Accounts(dir)) {
            db.register(id, "Alex", "fixture-pass", IP);
            db.setFactor(id, "totp", secret, -1);
        }
        try (Gate gate = start(ENABLED)) {
            Gate.Session incomplete = join(gate, online());
            incomplete.command("login fixture-pass", false);
            flush(gate, incomplete);
            assertTrue(incomplete.locked());
            incomplete.closeAfterTimeout();
            output.clear();
            Gate.Session full = join(gate, online());
            assertTrue(output.toString().contains("/login <password>"));
            full.command("login fixture-pass", false);
            flush(gate, full);
            long step = System.currentTimeMillis() / 30000L;
            String firstCode = Totp.code(secret, step);
            full.command("login " + firstCode, false);
            flush(gate, full);
            assertFalse(full.locked());
            full.closeAfterTimeout();
            Gate.Session next = join(gate, online());
            assertTrue(next.locked());
            next.command("login " + firstCode, false);
            flush(gate, next);
            assertTrue(next.locked());
            next.command("login " + Totp.code(secret, step + 1), false);
            flush(gate, next);
            assertFalse(next.locked());
            assertEquals(LoginEvent.Method.RECONNECT, logins.get(1).getMethod());
            assertTrue(logins.get(1).hasSecondFactor());
        }
    }
}
