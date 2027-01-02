package epochcraft.cn.qlogin;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** All operations run under the gate's connection-set lock. Nothing leaves the host. */
final class ReconnectWindow {
    private static final int MAX_PENDING = 1024;
    private final Map<UUID, Grant> pending = new LinkedHashMap<>();

    static final class Grant {
        private final VerifiedPeer peer;
        private final String name;
        private final long deadline;

        Grant(VerifiedPeer peer, String name, long deadline) {
            this.peer = peer;
            this.name = name;
            this.deadline = deadline;
        }

        boolean current(long now) { return now - deadline < 0; }
    }

    void clear() { pending.clear(); }
    void revoke(UUID id) { pending.remove(id); }

    void expire(long now) {
        Iterator<Grant> it = pending.values().iterator();
        // All outstanding grants use the same TTL. A policy reload clears the window.
        while (it.hasNext() && !it.next().current(now)) it.remove();
    }

    void issue(VerifiedPeer peer, String name, long now, int minutes) {
        expire(now);
        if (pending.size() >= MAX_PENDING) pending.remove(pending.keySet().iterator().next());
        pending.put(peer.id, new Grant(peer, name, now + TimeUnit.MINUTES.toNanos(minutes)));
    }

    Grant take(UUID id, String name, VerifiedPeer peer, long now) {
        expire(now);
        Grant grant = pending.remove(id); // A mismatched attempt consumes it too.
        return grant != null && grant.current(now) && grant.name.equals(name) && grant.peer.same(peer) ? grant : null;
    }
}
