package epochcraft.cn.qlogin;

import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.util.UUID;

/** Create one disposable account before the isolated server starts. */
public final class Seed {
    public static void main(String[] args) throws Exception {
        if (!args[1].matches("QTest[a-f0-9]{6}")) throw new IllegalArgumentException("Expected test name");
        try (Accounts db = new Accounts(Paths.get(args[0]))) {
            UUID id = UUID.nameUUIDFromBytes(("OfflinePlayer:" + args[1]).getBytes(StandardCharsets.UTF_8));
            db.register(id, args[1], System.getenv("FIXTURE_PASSWORD"), "127.0.0.1");
            db.setFactor(id, "totp", System.getenv("FIXTURE_SEED"), -1);
        }
    }
}
