package epochcraft.cn.qlogin.api;

import java.util.UUID;

/** One notification per completed sign-in. Data is immutable and excludes addresses and secrets. */
public final class LoginEvent {
    public enum Method { REGISTRATION, PASSWORD, ONLINE_MODE, FLOODGATE, RECONNECT }

    private final UUID playerId;
    private final String name;
    private final Method method;
    private final boolean secondFactor;

    public LoginEvent(UUID playerId, String name, Method method, boolean secondFactor) {
        this.playerId = playerId;
        this.name = name;
        this.method = method;
        this.secondFactor = secondFactor;
    }

    public UUID getPlayerId() { return playerId; }
    public String getName() { return name; }
    public Method getMethod() { return method; }
    public boolean hasSecondFactor() { return secondFactor; }
}
