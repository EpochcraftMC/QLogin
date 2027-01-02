package epochcraft.cn.qlogin;

import epochcraft.cn.qlogin.api.Identity;

import java.net.InetAddress;
import java.util.UUID;

/** Created only by a trusted host adapter. Never serialized, logged, or accepted from a player. */
final class VerifiedPeer {
    final Identity source;
    final UUID id;
    private final InetAddress address;
    private final UUID bridgeId;
    private final String xuid;
    private final boolean linked;

    private VerifiedPeer(Identity source, UUID id, InetAddress address, UUID bridgeId, String xuid, boolean linked) {
        this.source = source;
        this.id = id;
        this.address = address;
        this.bridgeId = bridgeId;
        this.xuid = xuid;
        this.linked = linked;
    }

    static VerifiedPeer online(UUID id, InetAddress address) {
        if (id == null || id.version() != 4 || !routable(address)) return null;
        return new VerifiedPeer(Identity.ONLINE_MODE, id, address, id, "", false);
    }

    static VerifiedPeer floodgate(UUID id, InetAddress address, UUID javaId, String xuid, boolean linked) {
        if (id == null || javaId == null || !routable(address) || xuid == null || !xuid.matches("[1-9][0-9]{0,19}"))
            return null;
        return new VerifiedPeer(Identity.FLOODGATE, id, address, javaId, xuid, linked);
    }

    private static boolean routable(InetAddress address) {
        return address != null && !address.isAnyLocalAddress() && !address.isLoopbackAddress()
                && !address.isMulticastAddress() && !address.isLinkLocalAddress();
    }

    boolean accepts(UUID account, String ip, Identity identity) {
        return id.equals(account) && source == identity && address.getHostAddress().equals(ip);
    }

    boolean same(VerifiedPeer next) {
        return next != null && source == next.source && id.equals(next.id) && address.equals(next.address)
                && bridgeId.equals(next.bridgeId) && xuid.equals(next.xuid) && linked == next.linked;
    }
}
