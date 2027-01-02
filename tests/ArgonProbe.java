package epochcraft.cn.qlogin;

import epochcraft.cn.qlogin.internal.bc.crypto.generators.Argon2BytesGenerator;
import epochcraft.cn.qlogin.internal.bc.crypto.params.Argon2Parameters;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** No external BC on the classpath. Check the isolated implementation in the actual distributable. */
public final class ArgonProbe {
    public static void main(String[] args) {
        byte[] salt = "disposable-fixt1".getBytes(StandardCharsets.UTF_8);
        Argon2BytesGenerator generator = new Argon2BytesGenerator();
        generator.init(new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id).withSalt(salt)
                .withMemoryAsKB(19456).withIterations(2).withParallelism(1).build());
        byte[] digest = new byte[32];
        generator.generateBytes("disposable-test".getBytes(StandardCharsets.UTF_8), digest);
        Base64.Encoder encoder = Base64.getEncoder().withoutPadding();
        String imported = ArgonPassword.LOONG + encoder.encodeToString(salt) + "$" + encoder.encodeToString(digest);
        if (!ArgonPassword.matches("disposable-test", imported) || ArgonPassword.matches("wrong", imported))
            throw new AssertionError("Packaged migration verifier unavailable");
        System.out.println("PASS isolated Argon2id compatibility");
    }
}
