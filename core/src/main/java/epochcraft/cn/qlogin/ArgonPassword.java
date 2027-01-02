package epochcraft.cn.qlogin;

import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;

/** Explicitly bounded import profiles. No memory, iteration or parallelism value comes from a row. */
final class ArgonPassword {
    static final String LIBRE = "$argon2id$v=19$m=16384,t=2,p=1$";
    static final String LOONG = "$argon2id$v=19$m=19456,t=2,p=1$";
    static final String CORE = "$argon2id$v=19$m=65536,t=3,p=1$";

    private ArgonPassword() {}

    static String libre(String parts, String salt) {
        if (parts == null || !parts.startsWith("19,2,16384$") || salt == null) return null;
        String digest = parts.substring(parts.indexOf('$') + 1);
        if (!canonical(salt, 16, true) || !canonical(digest, 32, true)) return null;
        return LIBRE + salt.replace("=", "") + "$" + digest.replace("=", "");
    }

    private static boolean canonical(String value, int size, boolean padded) {
        try {
            byte[] data = Base64.getDecoder().decode(value);
            Base64.Encoder encoder = Base64.getEncoder();
            if (!padded) encoder = encoder.withoutPadding();
            return data.length == size && value.equals(encoder.encodeToString(data));
        } catch (IllegalArgumentException malformed) { return false; }
    }

    static boolean valid(String value, String profile) {
        if (value == null || value.length() > 128 || !value.startsWith(profile)) return false;
        String[] fields = value.substring(profile.length()).split("\\$", -1);
        return fields.length == 2 && canonical(fields[0], 16, false)
                && canonical(fields[1], CORE.equals(profile) ? 16 : 32, false);
    }

    static boolean matches(String password, String saved) {
        String profile = saved.startsWith(CORE) ? CORE : saved.startsWith(LIBRE) ? LIBRE : LOONG;
        if (!valid(saved, profile)) return false;
        String[] fields = saved.substring(profile.length()).split("\\$");
        byte[] salt = Base64.getDecoder().decode(fields[0]);
        byte[] expected = Base64.getDecoder().decode(fields[1]);
        byte[] actual = new byte[expected.length];
        byte[] input = password.getBytes(StandardCharsets.UTF_8);
        Argon2Parameters parameters = new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                .withVersion(Argon2Parameters.ARGON2_VERSION_13).withParallelism(1)
                .withMemoryAsKB(CORE.equals(profile) ? 65536 : LIBRE.equals(profile) ? 16384 : 19456)
                .withIterations(CORE.equals(profile) ? 3 : 2).withSalt(salt).build();
        try {
            Argon2BytesGenerator generator = new Argon2BytesGenerator();
            generator.init(parameters);
            generator.generateBytes(input, actual);
            return MessageDigest.isEqual(expected, actual);
        } finally {
            Arrays.fill(input, (byte) 0);
            Arrays.fill(actual, (byte) 0);
            parameters.clear();
        }
    }
}
