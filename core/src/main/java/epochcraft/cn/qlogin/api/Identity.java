package epochcraft.cn.qlogin.api;

/** Host assertions only. Never construct these from a username, UUID pattern or a client packet. */
public enum Identity {
    UNVERIFIED, ONLINE_MODE, FLOODGATE, GEYSER
}
