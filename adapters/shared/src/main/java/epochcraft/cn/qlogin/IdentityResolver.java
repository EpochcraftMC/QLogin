package epochcraft.cn.qlogin;

import epochcraft.cn.qlogin.api.Identity;
import java.net.InetAddress;
import java.util.UUID;

/** Optional server-side bridges. Never trust display prefixes, an XUID supplied by a client or a name lookup. */
public final class IdentityResolver {
    private IdentityResolver() {}

    public static Identity resolve(UUID id, boolean authenticatedServer) {
        try {
            Class<?> floodgate = optional("org.geysermc.floodgate.api.FloodgateApi");
            if (floodgate != null) {
                Object api = floodgate.getMethod("getInstance").invoke(null);
                if (Boolean.TRUE.equals(floodgate.getMethod("isFloodgatePlayer", UUID.class).invoke(api, id))) {
                    return floodgate.getMethod("getPlayer", UUID.class).invoke(api, id) != null
                            ? Identity.FLOODGATE : Identity.UNVERIFIED;
                }
            }
            Class<?> geyser = optional("org.geysermc.geyser.api.GeyserApi");
            if (geyser != null) {
                Object api = geyser.getMethod("api").invoke(null);
                if (geyser.getMethod("connectionByUuid", UUID.class).invoke(api, id) != null) {
                    return Identity.GEYSER;
                }
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            return Identity.UNVERIFIED;
        }
        return authenticatedServer && id.version() == 4 ? Identity.ONLINE_MODE : Identity.UNVERIFIED;
    }

    /** A normal identity assertion remains sufficient for the configured first-factor policies only. */
    public static Gate.Session open(Gate gate, UUID id, String name, String ip, boolean online, InetAddress raw) {
        Identity identity = resolve(id, online);
        VerifiedPeer peer = gate.acceptsDirectPeers() ? directPeer(id, identity, raw) : null;
        return gate.connect(id, name, ip, identity, peer);
    }

    static VerifiedPeer directPeer(UUID id, Identity identity, InetAddress raw) {
        if (raw == null) return null;
        if (identity == Identity.ONLINE_MODE) return VerifiedPeer.online(id, raw);
        if (identity != Identity.FLOODGATE) return null;
        try {
            Class<?> apiType = optional("org.geysermc.floodgate.api.FloodgateApi");
            Class<?> type = optional("org.geysermc.floodgate.api.player.FloodgatePlayer");
            if (type == null || apiType == null) return null;
            Object api = apiType.getMethod("getInstance").invoke(null);
            Object player = apiType.getMethod("getPlayer", UUID.class).invoke(api, id);
            if (player == null || !Boolean.FALSE.equals(type.getMethod("isFromProxy").invoke(player))
                    || !id.equals(type.getMethod("getCorrectUniqueId").invoke(player))) return null;
            UUID bridge = (UUID) type.getMethod("getJavaUniqueId").invoke(player);
            String xuid = (String) type.getMethod("getXuid").invoke(player);
            boolean linked = (boolean) type.getMethod("isLinked").invoke(player);
            if (!linked && !id.equals(bridge)) return null;
            return VerifiedPeer.floodgate(id, raw, bridge, xuid, linked);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            return null;
        }
    }

    private static Class<?> optional(String name) {
        try {
            return Class.forName(name, false, IdentityResolver.class.getClassLoader());
        } catch (ClassNotFoundException absent) {
            return null;
        }
    }
}
