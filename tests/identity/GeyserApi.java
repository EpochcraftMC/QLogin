package org.geysermc.geyser.api;

import java.util.UUID;

public final class GeyserApi {
    public static boolean connected;
    public static GeyserApi api() { return new GeyserApi(); }
    public Object connectionByUuid(UUID id) { return connected ? new Object() : null; }
}
