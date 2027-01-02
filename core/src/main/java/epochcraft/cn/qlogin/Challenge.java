package epochcraft.cn.qlogin;

import java.security.SecureRandom;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/** A single-use, purpose-bound value. Only a successful TLS delivery activates it. */
final class Challenge {
    private static final SecureRandom RANDOM = new SecureRandom();
    final String address;
    final boolean recovery;
    final long until;
    final String code;
    volatile int remaining = 5;
    volatile boolean sent;

    Challenge(String address, boolean recovery, long now, int seconds) {
        this.address = address;
        this.recovery = recovery;
        this.until = now + TimeUnit.SECONDS.toNanos(seconds);
        this.code = String.format(Locale.ROOT, "%08d", RANDOM.nextInt(100000000));
    }
}
