package epochcraft.cn.qlogin;

import epochcraft.cn.qlogin.api.Identity;
import org.geysermc.floodgate.api.FloodgateApi;
import org.geysermc.geyser.api.GeyserApi;
import java.util.UUID;

public final class IdentityTest {
    private static final UUID JAVA = UUID.randomUUID();
    private static void expect(boolean online, Identity expected) {
        if (IdentityResolver.resolve(JAVA, online) != expected) throw new AssertionError(expected);
    }
    public static void main(String[] args) {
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
        FloodgateApi.unavailable = true;
        expect(true, Identity.UNVERIFIED);
        System.out.println("PASS optional identity API contract with simulated Geyser and Floodgate providers");
    }
}
