package epochcraft.cn.qlogin;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Each phase is a fresh JVM using an actual packaged JAR. Use tools/upgrade_test.py. */
public final class UpgradeProbe {
    private static final UUID ID = UUID.nameUUIDFromBytes("OfflinePlayer:QTest".getBytes(StandardCharsets.UTF_8));
    private static final String SAMPLE = "$2a$06$PiQp.CeKpqu5VD028iDKSuwbR/iSYqteilco55yTcsO50db682d2G";

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("Upgrade fixture assertion failed");
    }

    private static void tick(Gate gate, Gate.Session session) throws Exception {
        gate.console("status").get(60, TimeUnit.SECONDS);
        session.tick(message -> {}, reason -> { throw new AssertionError("Unexpected kick"); });
    }

    public static void main(String[] args) throws Exception {
        Path dir = Paths.get(args[0]);
        String phase = args[1];
        if ("baseline".equals(phase)) {
            Files.createDirectories(dir);
            Files.write(dir.resolve("loginmod.json"), ("{\"language\":\"custom\",\"login_timeout_seconds\":180,"
                    + "\"password_min_length\":9,\"unknown_local_option\":17}").getBytes(StandardCharsets.UTF_8));
            Path lang = Files.createDirectories(dir.resolve("lang"));
            Files.write(lang.resolve("custom.json"), "{\"command.denied\":\"Fixture\"}".getBytes(StandardCharsets.UTF_8));
            try (Gate gate = new Gate(dir)) {
                Gate.Session player = gate.connect(ID, "QTest", "192.0.2.10");
                tick(gate, player);
                check(player.command("/reg fixture-pass fixture-pass", false));
                tick(gate, player);
                check(!player.locked());
                player.command("/logout", false);
                check(player.locked());
                player.close();
                Gate.Session next = gate.connect(ID, "QTest", "192.0.2.10");
                tick(gate, next);
                check(next.locked());
                next.command("/log fixture-pass", false);
                tick(gate, next);
                check(!next.locked());
            }
            try (Accounts db = new Accounts(dir)) {
                db.setFactor(ID, "email", "test@example.org", -1);
                db.setFactor(ID, "totp", Totp.generate(), -1);
            }
        } else {
            Settings cfg = Settings.read(dir);
            check(cfg.login_timeout_seconds == 180 && cfg.password_min_length == 9);
            check("Fixture".equals(cfg.text("command.denied")));
            String secret;
            try (Accounts db = new Accounts(dir)) {
                check(ID.equals(db.find("QTest")));
                check(!db.hasName("Candidate"));
                check("test@example.org".equals(db.factor(ID, "email")));
                secret = db.factor(ID, "totp");
                check(secret != null && !secret.isEmpty());
            }
            try (Gate gate = new Gate(dir)) {
                Gate.Session session = gate.connect(ID, "QTest", "192.0.2.10");
                tick(gate, session);
                check(session.locked());
                session.command("/l fixture-pass", false);
                tick(gate, session);
                check(session.locked());
                session.command("/login " + Totp.code(secret, System.currentTimeMillis() / 30000L), false);
                tick(gate, session);
                check(!session.locked());
                session.command("logout", false);
                check(session.locked());
                session.close();
                if ("upgrade".equals(phase)) {
                    check(gate.console("doctor").get().contains("key=sample-ok config=legacy"));
                    check(gate.console("reset QTest obsolete-argument").get().contains("without a password"));
                    Path source = Files.createDirectory(dir.resolve("import")).resolve("accounts.csv");
                    Files.write(source, Arrays.asList("uuid,username,password_hash",
                            UUID.randomUUID() + ",Candidate," + SAMPLE), StandardCharsets.UTF_8);
                    byte[] db = Files.readAllBytes(dir.resolve("players.db"));
                    byte[] before = Files.readAllBytes(source);
                    check(gate.console("migrate preview csv").get().contains("eligible=1"));
                    check(Arrays.equals(before, Files.readAllBytes(source)));
                    check(Arrays.equals(db, Files.readAllBytes(dir.resolve("players.db"))));
                    check(gate.console("migrate apply csv").get().startsWith("Imported"));
                    check(gate.console("info Candidate").get().startsWith("Candidate"));
                } else check("restore".equals(phase));
            }
        }
        System.out.println("PASS " + phase);
    }
}
