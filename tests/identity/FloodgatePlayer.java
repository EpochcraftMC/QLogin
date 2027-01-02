package org.geysermc.floodgate.api.player;

import java.util.UUID;

/** Only used by the packaged-adapter contract test. */
public final class FloodgatePlayer {
    public static boolean proxy, linked, changed;
    public static String xuid = "1234567890";
    private final UUID id;
    public FloodgatePlayer(UUID id) { this.id = id; }
    public UUID getJavaUniqueId() { return id; }
    public UUID getCorrectUniqueId() { return changed ? new UUID(0, 0) : id; }
    public String getXuid() { return xuid; }
    public boolean isFromProxy() { return proxy; }
    public boolean isLinked() { return linked; }
}
