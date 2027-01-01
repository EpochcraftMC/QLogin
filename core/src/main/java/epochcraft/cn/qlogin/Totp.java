package epochcraft.cn.qlogin;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Locale;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** RFC 6238 with SHA-1, six digits, a 30-second step and one step of clock drift. */
final class Totp {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

    static String generate() {
        StringBuilder secret = new StringBuilder(32);
        for (int i = 0; i < 32; i++) secret.append(ALPHABET.charAt(RANDOM.nextInt(32)));
        return secret.toString();
    }

    static String code(String secret, long step) {
        if (secret.length() != 32) throw new IllegalArgumentException("Invalid authenticator key");
        byte[] bytes = new byte[20];
        int bits = 0, buffer = 0, index = 0;
        for (int i = 0; i < secret.length(); i++) {
            int value = ALPHABET.indexOf(secret.charAt(i));
            if (value < 0) throw new IllegalArgumentException("Invalid authenticator key");
            buffer = (buffer << 5) | value;
            bits += 5;
            if (bits >= 8) bytes[index++] = (byte)(buffer >> (bits -= 8));
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(bytes, "HmacSHA1"));
            byte[] digest = mac.doFinal(ByteBuffer.allocate(8).putLong(step).array());
            int offset = digest[digest.length - 1] & 15;
            int value = ByteBuffer.wrap(digest, offset, 4).getInt() & Integer.MAX_VALUE;
            return String.format(Locale.ROOT, "%06d", value % 1000000);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC unavailable", e);
        } finally {
            java.util.Arrays.fill(bytes, (byte) 0);
        }
    }

    static long match(String secret, String input, long nowMillis) {
        if (!input.matches("[0-9]{6}")) return -1;
        long step = nowMillis / 30000L;
        for (int offset : new int[] {0, -1, 1}) {
            if (equal(code(secret, step + offset), input)) return step + offset;
        }
        return -1;
    }

    static boolean equal(String expected, String input) {
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), input.getBytes(StandardCharsets.UTF_8));
    }
}
