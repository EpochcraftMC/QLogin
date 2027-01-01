package epochcraft.cn.qlogin;

import epochcraft.cn.qlogin.api.Identity;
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

    private static Class<?> optional(String name) {
        try {
            return Class.forName(name, false, IdentityResolver.class.getClassLoader());
        } catch (ClassNotFoundException absent) {
            return null;
        }
    }
}
