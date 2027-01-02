package epochcraft.cn.qlogin.paper.listener;

import epochcraft.cn.qlogin.Gate;
import epochcraft.cn.qlogin.api.LoginEvent;
import epochcraft.cn.qlogin.api.QLoginApi;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Runs against the actual shaded plugin and private temporary SQLite database. */
public final class PaperTest {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }
    public static void main(String[] args) throws Exception {
        Path dir = Paths.get(args[0]);
        for (String label : new String[]{"login","l","log","register","reg","recover"}) {
            check(Gate.allowed(label));
        }
        for (String label : new String[]{"qlogin","loginmod","logout","changepassword","help","",
                "loginextra","/","account","minecraft:login"}) {
            check(!Gate.allowed(label));
        }
        UUID id = UUID.randomUUID();
        List<LoginEvent> events = new ArrayList<>();
        List<String> kicks = new ArrayList<>();
        try (Gate gate = new Gate(dir)) {
            QLoginApi api = gate;
            api.onLogin(events::add);
            Gate.Session session = gate.connect(id, "Alex", "192.0.2.8");
            check(session.command("/qlogin status", true) && session.locked());
            check(session.command("/reg paper-test paper-test", false));
            gate.console("status").get(30, TimeUnit.SECONDS);
            check(session.locked());
            session.tick(s -> {}, kicks::add);
            check(events.size() == 1 && api.isAuthenticated(id) && !session.locked());
            check(session.complete("account", new String[]{"totp",""},false).contains("setup"));
            check(!session.complete("qlogin", new String[]{""},true).contains("reset"));
            check(session.command("/account logout", false) && session.locked());
            check(session.complete("account", new String[]{""},true).isEmpty());
            check(session.command("help", true));
            session.close();
        }
        try (Gate gate = new Gate(dir)) {
            Gate.Session session = gate.connect(id, "Alex", "192.0.2.8");
            check(session.command("/login paper-test", false));
            gate.console("status").get(30, TimeUnit.SECONDS);
            session.tick(s -> {}, kicks::add);
            check(!session.locked() && kicks.isEmpty());
        }
        Files.createDirectories(dir.resolve("import"));
        UUID imported = UUID.randomUUID();
        Files.write(dir.resolve("import/accounts.csv"), java.util.Arrays.asList("uuid,username,password_hash",
                imported + ",Steve,$2y$06$PiQp.CeKpqu5VD028iDKSuwbR/iSYqteilco55yTcsO50db682d2G"));
        try (Gate gate = new Gate(dir)) {
            check(gate.console("doctor").get(30, TimeUnit.SECONDS).contains("db=readable"));
            check(gate.console("migrate apply csv").get(30, TimeUnit.SECONDS).startsWith("No changes"));
            check(gate.console("migrate preview csv").get(30, TimeUnit.SECONDS).contains("eligible=1"));
            check(gate.console("migrate apply csv").get(30, TimeUnit.SECONDS).startsWith("Imported"));
            Gate.Session session = gate.connect(imported, "Steve", "192.0.2.9");
            check(session.command("/login Example-User", false));
            gate.console("status").get(30, TimeUnit.SECONDS);
            session.tick(s -> {}, kicks::add);
            check(!session.locked() && kicks.isEmpty());
        }
        check(Files.exists(dir.resolve("lang/zh_cn.json")));
        System.out.println("PASS Paper command policy, SQLite, login event, logout and persisted password");
    }
}
