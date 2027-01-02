package epochcraft.cn.qlogin;

import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;

/** Only the two-field DirectAuth schema-2 encoding. Upgrade to native storage on successful login. */
final class DirectAuthPassword {
    static final String PREFIX = "directauth-v2$";

    private DirectAuthPassword() {}

    static boolean valid(String stored) {
        if (stored == null || !stored.startsWith(PREFIX)) return false;
        String value = stored.substring(PREFIX.length());
        return value.length() == 69 && value.charAt(24) == ':' &&
                canonical(value.substring(0, 24), 16) && canonical(value.substring(25), 32);
    }

    private static boolean canonical(String encoded, int length) {
        try {
            byte[] raw = Base64.getDecoder().decode(encoded);
            return raw.length == length && Base64.getEncoder().encodeToString(raw).equals(encoded);
        } catch (IllegalArgumentException malformed) {
            return false;
        }
    }

    static boolean matches(String password, String stored) {
        if (!valid(stored)) return false;
        String value = stored.substring(PREFIX.length());
        byte[] salt = Base64.getDecoder().decode(value.substring(0, 24));
        byte[] expected = Base64.getDecoder().decode(value.substring(25));
        char[] chars = password.toCharArray();
        try {
            // DirectAuth records do not encode which of the two released work factors was used.
            return MessageDigest.isEqual(expected, PasswordReset.derive(chars, salt, 100_000))
                    || MessageDigest.isEqual(expected, PasswordReset.derive(chars, salt, 10_000));
        } finally {
            Arrays.fill(chars, '\0');
        }
    }
}
