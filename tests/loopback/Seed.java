package epochcraft.cn.qlogin;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.UUID;

/** Create one disposable account before the isolated server starts. */
public final class Seed {
    private static UUID offline(String name) {
        if (!name.matches("QTest[a-f0-9]{6}")) throw new IllegalArgumentException("Expected test name");
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
    }

    private static String profile(String name) {
        return "{\"uuid\":\"" + offline(name) + "\",\"name\":\"" + name + "\"}";
    }

    public static void main(String[] args) throws Exception {
        // Both players may join the loopback world. Only the operator has an existing QLogin account.
        String allow = "[" + profile(args[1]) + "," + profile(args[2]) + "]";
        Files.write(Paths.get(args[3], "whitelist.json"), allow.getBytes(StandardCharsets.UTF_8));
        try (Accounts db = new Accounts(Paths.get(args[0]))) {
            UUID id = offline(args[1]);
            db.register(id, args[1], System.getenv("FIXTURE_PASSWORD"), "127.0.0.1");
            db.setFactor(id, "totp", System.getenv("FIXTURE_SEED"), -1);
        }
    }
}
