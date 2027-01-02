package org.geysermc.floodgate.api;

import java.util.UUID;

/** Test double, never included in a server download. */
public final class FloodgateApi {
    public static boolean present;
    public static boolean connected;
    public static boolean unavailable;
    public static FloodgateApi getInstance() {
        if (unavailable) throw new IllegalStateException("No provider");
        return new FloodgateApi();
    }
    public boolean isFloodgatePlayer(UUID id) { return present; }
    public Object getPlayer(UUID id) { return connected ? new org.geysermc.floodgate.api.player.FloodgatePlayer(id) : null; }
}
