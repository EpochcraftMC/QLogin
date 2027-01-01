package epochcraft.cn.qlogin;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Worker-confined limits survive reconnects. A different account cannot clear IP limits. */
final class Throttle {
    private static final class Entry {
        int count;
        long until;
    }
    private final Map<String, Entry> failures = new HashMap<>();
    private final Map<String, Long> sent = new HashMap<>();
    private long cleanup;

    private void expire(long now) {
        if (now - cleanup >= 0 || cleanup == 0) {
            failures.values().removeIf(e -> now - e.until >= 0);
            sent.values().removeIf(deadline -> now - deadline >= 0);
            cleanup = now + TimeUnit.MINUTES.toNanos(1);
        }
    }

    private Entry current(String key, long now) {
        Entry entry = failures.get(key);
        return entry == null || now - entry.until >= 0 ? null : entry;
    }

    boolean banned(UUID id, String ip, long now, int limit) {
        expire(now);
        if (limit == 0) return false;
        Entry a = current("user/" + id, now), b = current("ip/" + ip, now);
        return (a != null && a.count >= limit) || (b != null && b.count >= limit);
    }

    int fail(UUID id, String ip, long now, int seconds) {
        int count = 0;
        for (String key : new String[]{"user/" + id, "ip/" + ip}) {
            Entry entry = current(key, now);
            if (entry == null) failures.put(key, entry = new Entry());
            entry.until = now + TimeUnit.SECONDS.toNanos(Math.max(1, seconds));
            count = Math.max(count, ++entry.count);
        }
        return count;
    }

    void success(UUID id) { failures.remove("user/" + id); }

    boolean mail(UUID id, String ip, String destination, long now, int seconds) {
        expire(now);
        String[] keys = {"user/" + id, "ip/" + ip, "email/" + destination.toLowerCase(java.util.Locale.ROOT)};
        for (String key : keys) {
            Long previous = sent.get(key);
            if (previous != null && now - previous < 0) return false;
        }
        for (String key : keys) sent.put(key, now + TimeUnit.SECONDS.toNanos(seconds));
        return true;
    }
}
