package epochcraft.cn.qlogin;

import epochcraft.cn.qlogin.api.Identity;
import org.geysermc.floodgate.api.FloodgateApi;
import org.geysermc.floodgate.api.player.FloodgatePlayer;
import org.geysermc.geyser.api.GeyserApi;
import epochcraft.cn.qlogin.api.LoginEvent;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

public final class IdentityTest {
    private static final UUID JAVA = UUID.randomUUID();
    private static void expect(boolean online, Identity expected) {
        if (IdentityResolver.resolve(JAVA, online) != expected) throw new AssertionError(expected);
    }
    private static void tick(Gate gate, Gate.Session player, boolean locked) throws Exception {
        gate.console("status").get(30, TimeUnit.SECONDS);
        player.tick(ignored -> {}, reason -> { throw new AssertionError("Unexpected disconnect"); });
        if (player.locked() != locked) throw new AssertionError("Wrong connection state");
    }

    private static void checkReconnect(InetAddress raw, boolean bedrock) throws Exception {
        FloodgateApi.unavailable = FloodgatePlayer.proxy = FloodgatePlayer.linked = FloodgatePlayer.changed = false;
        GeyserApi.connected = FloodgateApi.connected = FloodgateApi.present = bedrock;
        Path dir = Files.createTempDirectory("identity-check");
        Files.write(dir.resolve("loginmod.json"), Collections.singletonList(
                "{\"reconnect_grace_minutes\":1,\"reconnect_trusted_direct\":true}"));
        List<LoginEvent.Method> events = new ArrayList<>();
        try (Gate gate = new Gate(dir)) {
            gate.onLogin(event -> events.add(event.getMethod()));
            Gate.Session a = IdentityResolver.open(gate, JAVA, "Alex", raw.getHostAddress(), !bedrock, raw);
            tick(gate, a, true);
            a.command("reg sample-password sample-password", false);
            tick(gate, a, false);
            a.closeAfterTimeout();
            Gate.Session b = IdentityResolver.open(gate, JAVA, "Alex", raw.getHostAddress(), !bedrock, raw);
            tick(gate, b, false);
            if (events.size() != 2 || events.get(1) != LoginEvent.Method.RECONNECT) throw new AssertionError();
            b.closeAfterTimeout();
            Gate.Session c = IdentityResolver.open(gate, JAVA, "Alex", raw.getHostAddress(), !bedrock, raw);
            tick(gate, c, true);
            c.command("login sample-password", false);
            tick(gate, c, false);
            c.closeAfterTimeout();
            // A proxy assertion or missing socket must consume no identity privileges.
            FloodgatePlayer.proxy = bedrock;
            Gate.Session d = IdentityResolver.open(gate, JAVA, "Alex", raw.getHostAddress(), !bedrock,
                    bedrock ? raw : null);
            tick(gate, d, true);
            d.close();
            FloodgatePlayer.proxy = false;
            Gate.Session e = IdentityResolver.open(gate, JAVA, "Alex", raw.getHostAddress(), !bedrock, raw);
            tick(gate, e, true);
            if (events.size() != 3) throw new AssertionError();
        }
    }

    public static void main(String[] args) throws Exception {
        expect(false, Identity.UNVERIFIED);
        expect(true, Identity.ONLINE_MODE);
        if (IdentityResolver.resolve(UUID.nameUUIDFromBytes(new byte[]{1}), true) != Identity.UNVERIFIED)
            throw new AssertionError("Offline UUID trusted");
        GeyserApi.connected = true;
        expect(true, Identity.GEYSER);
        FloodgateApi.present = true;
        expect(true, Identity.UNVERIFIED);
        FloodgateApi.connected = true;
        expect(false, Identity.FLOODGATE);
        java.net.InetAddress raw = java.net.InetAddress.getByName("192.0.2.12");
        VerifiedPeer peer = IdentityResolver.directPeer(JAVA, Identity.FLOODGATE, raw);
        if (peer == null || !peer.same(IdentityResolver.directPeer(JAVA, Identity.FLOODGATE, raw)))
            throw new AssertionError("Missing Floodgate binding");
        if (IdentityResolver.directPeer(JAVA, Identity.GEYSER, raw) != null) throw new AssertionError();
        FloodgatePlayer.linked = true;
        if (peer.same(IdentityResolver.directPeer(JAVA, Identity.FLOODGATE, raw))) throw new AssertionError();
        FloodgatePlayer.linked = false;
        FloodgatePlayer.changed = true;
        if (IdentityResolver.directPeer(JAVA, Identity.FLOODGATE, raw) != null) throw new AssertionError();
        FloodgatePlayer.changed = false;
        FloodgatePlayer.proxy = true;
        if (IdentityResolver.directPeer(JAVA, Identity.FLOODGATE, raw) != null) throw new AssertionError();
        FloodgateApi.unavailable = true;
        expect(true, Identity.UNVERIFIED);
        checkReconnect(raw, true);
        checkReconnect(raw, false);
        System.out.println("PASS packaged reconnect with simulated Java, Geyser and Floodgate providers");
    }
}
