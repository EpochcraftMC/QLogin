package epochcraft.cn.qlogin.api;

import java.util.UUID;
import java.util.function.Consumer;

/** A read-only view of the live service. Never grants login or exposes credentials. */
public interface QLoginApi {
    /** True when this UUID has a live authenticated connection. Use Session.locked for enforcement. */
    boolean isAuthenticated(UUID playerId);

    /** Invoked by the host thread. Close the returned subscription when your integration stops. */
    AutoCloseable onLogin(Consumer<LoginEvent> listener);
}
