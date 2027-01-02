package epochcraft.cn.qlogin;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/** All operations run under the gate's connection-set lock. Nothing leaves the host. */
final class ReconnectWindow {
    private static final int MAX_PENDING = 1024;
    private final Map<UUID, Grant> pending = new LinkedHashMap<>();

    private final Object lock;
    private final LongSupplier clock;
    private ScheduledExecutorService expiry;

    ReconnectWindow(Object lock, LongSupplier clock) {
        this.lock = lock;
        this.clock = clock;
    }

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

    void clear() {
        pending.clear();
        if (expiry != null) {
            expiry.shutdownNow();
            expiry = null;
        }
    }
    void revoke(UUID id) { pending.remove(id); }

    private void expire(long now) {
        Iterator<Grant> it = pending.values().iterator();
        // All outstanding grants use the same TTL. A policy reload clears the window.
        while (it.hasNext() && !it.next().current(now)) it.remove();
    }

    void issue(VerifiedPeer peer, String name, long now, int minutes) {
        expire(now);
        if (pending.size() >= MAX_PENDING) pending.remove(pending.keySet().iterator().next());
        pending.remove(peer.id);
        pending.put(peer.id, new Grant(peer, name, now + TimeUnit.MINUTES.toNanos(minutes)));
        if (expiry == null) {
            expiry = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread worker = new Thread(r, "QLogin reconnect expiry");
                worker.setDaemon(true);
                return worker;
            });
            schedule(expiry, now);
        }
    }

    // One alarm for the oldest entry, independent of player ticks. Drop the thread on an empty server.
    private void schedule(ScheduledExecutorService timer, long now) {
        long delay = pending.values().iterator().next().deadline - now;
        timer.schedule(() -> {
            synchronized (lock) {
                if (timer != expiry) return;
                long current = clock.getAsLong();
                expire(current);
                if (pending.isEmpty()) clear();
                else schedule(timer, current);
            }
        }, delay, TimeUnit.NANOSECONDS);
    }

    Grant take(UUID id, String name, VerifiedPeer peer, long now) {
        expire(now);
        Grant grant = pending.remove(id); // A mismatched attempt consumes it too.
        return grant != null && grant.current(now) && grant.name.equals(name) && grant.peer.same(peer) ? grant : null;
    }
}
