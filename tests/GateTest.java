package epochcraft.cn.qlogin;

import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Execute in a temporary working directory with the packaged driver and language files. */
public final class GateTest implements ModGate.Player {
    final UUID uuid = UUID.randomUUID();
    final List<String> replies = new ArrayList<>();
    final List<String> screens = new ArrayList<>();
    final List<epochcraft.cn.qlogin.api.LoginEvent> events = new ArrayList<>();
    String kicked;
    boolean mounted, stuck;
    public boolean qlogin$detach() {
        if (stuck) return false;
        mounted = false;
        return true;
    }
    public UUID qlogin$id() { return uuid; }
    public String qlogin$name() { return "TestPlayer"; }
    public String qlogin$ip() { return "192.0.2.8"; }
    public boolean qlogin$online() { return false; }
    public void qlogin$display(String t, String sub, String bar) { screens.add(t + " " + sub + " " + bar); }
    public boolean qlogin$admin() { return true; }
    public void qlogin$say(String s) { replies.add(s); }
    public void qlogin$kick(String s) { kicked=s; }

    static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    void until(Object key,BooleanSupplier done) throws Exception {
        long end=System.nanoTime()+15_000_000_000L;
        do {
            ModGate.tick(key,this);
            if (done.getAsBoolean()) return;
            Thread.sleep(10);
        } while (System.nanoTime() < end);
        throw new AssertionError("Timed out. Messages="+replies+" kick="+kicked);
    }

    void checkLocked(Object key) {
        check(ModGate.locked(key));
        for (String name:new String[]{"help","say","qlogin","loginmod","logout","account","changepassword","loginextra","minecraft:help","other:login",""}) {
            check(!Gate.allowed(name));
            check(ModGate.command(key,name,true));
        }
    }

    void session() throws Exception {
        AutoCloseable listener = ModGate.api().onLogin(events::add);
        Object key=new Object();
        checkLocked(key);
        mounted = true;
        until(key,() -> !replies.isEmpty());
        check(!mounted);
        check(screens.stream().anyMatch(line -> line.contains("/register") && line.contains("remaining")));
        checkLocked(key);
        check(ModGate.command(key,"reg test-registration test-registration",false));
        until(key,() -> !ModGate.locked(key));
        check(!ModGate.command(key,"help",false));
        check(events.size() == 1 && events.get(0).getPlayerId().equals(uuid));
        check(ModGate.api().isAuthenticated(uuid));
        mounted = true;
        ModGate.tick(key, this);
        check(mounted);
        check(ModGate.complete(key,"account","totp ",false).equals(Collections.singletonList("setup")));
        check(ModGate.complete(key,"account","password ",false).isEmpty());
        check(ModGate.complete(key,"qlogin","",false).isEmpty());
        check(!ModGate.complete(key,"qlogin","",true).contains("reset"));
        check(ModGate.command(key,"account logout",false));
        check(ModGate.complete(key,"account","",true).isEmpty());
        ModGate.tick(key, this);
        check(!mounted);
        checkLocked(key);
        ModGate.leave(key);
        checkLocked(key);
        Object next=new Object();
        replies.clear();
        until(next,() -> !replies.isEmpty());
        checkLocked(next);
        check(ModGate.command(next,"login test-registration",false));
        until(next,() -> !ModGate.locked(next));
        check(!ModGate.command(next,"help",false));
        check(events.size() == 2 && !events.get(1).hasSecondFactor());
        listener.close();
        replies.clear();
        check(ModGate.command(next,"loginmod reload",false));
        until(next,() -> !replies.isEmpty());
        check(replies.get(0).contains("Permission denied"));
        replies.clear();
        check(ModGate.command(next,"loginmod status",true));
        until(next,() -> !replies.isEmpty());
        check(replies.get(0).contains("QLogin"));
        replies.clear();
        check(ModGate.command(next,"qlogin doctor",false));
        until(next,() -> !replies.isEmpty());
        check(replies.get(0).contains("Permission denied"));
        replies.clear();
        check(ModGate.command(next,"loginmod doctor",true));
        until(next,() -> !replies.isEmpty());
        check(replies.get(0).contains("db=readable key=unused"));
        replies.clear();
        check(ModGate.command(next,"account password test-registration new-registration",false));
        until(next,() -> replies.contains("Password changed successfully"));
        check(ModGate.command(next,"logout",false));
        checkLocked(next);
        ModGate.leave(next);
        checkLocked(next);
        check(!ModGate.api().isAuthenticated(uuid));
        check(kicked == null);
        stuck = mounted = true;
        ModGate.tick(next, this);
        check(kicked != null && ModGate.locked(next));
        System.out.println("PASS registration, login, admin check, logout, reconnect and pre-login restrictions");
    }

    static String hex(byte[] b) {
        StringBuilder s=new StringBuilder();
        for (byte x:b) s.append(String.format("%02x",x&255));
        return s.toString();
    }

    void database(boolean split) throws Exception {
        Path dir=Files.createTempDirectory(Paths.get("."),"accounts");
        String file=split?"loginmod.db":"players.db";
        String url="jdbc:sqlite:"+dir.resolve(file).toAbsolutePath();
        byte[] salt=new byte[32];
        Arrays.fill(salt,(byte)35);
        String oldSalt=hex(salt).substring(0,32);
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        sha.update(split?oldSalt.getBytes(StandardCharsets.UTF_8):salt);
        String saved=hex(sha.digest("sample".getBytes(StandardCharsets.UTF_8)));
        if (!split) {
            saved=hex(salt)+"$"+saved;
            try (Accounts ignored=new Accounts(dir)) {}
        }
        try (Connection c=DriverManager.getConnection(url); Statement st=c.createStatement()) {
            if (split) st.execute("CREATE TABLE players (uuid TEXT PRIMARY KEY, username TEXT NOT NULL, password_hash TEXT NOT NULL, salt TEXT NOT NULL,last_ip TEXT,last_login TIMESTAMP,registered_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
            String sql="INSERT INTO players(uuid,username,password_hash,"+(split?"salt":"register_time")+") VALUES(?,?,?,?)";
            try (PreparedStatement ps=c.prepareStatement(sql)) {
                ps.setString(1,uuid.toString()); ps.setString(2,"TestPlayer");
                ps.setString(3,saved); ps.setString(4,split?oldSalt:"100");
                ps.executeUpdate();
            }
        }
        try (Accounts a=new Accounts(dir)) {
            check(a.exists(uuid) && a.find("TestPlayer").equals(uuid));
            check(!a.verify(uuid,"incorrect"));
            UUID imported = UUID.randomUUID();
            a.insert(imported, "Imported", "$2a$06$PiQp.CeKpqu5VD028iDKSuwbR/iSYqteilco55yTcsO50db682d2G", "");
            check(!a.verify(imported, "wrong"));
            check(a.verify(imported, "Example-User"));
            check(a.verify(uuid,"sample"));
            a.success(uuid,"TestPlayer","192.0.2.8");
            check(!a.info(uuid).contains(saved));
            a.change(uuid,"new-password");
            try { a.register(uuid,"Duplicate","ignored","192.0.2.8"); throw new AssertionError(); }
            catch (SQLException expected) { check(a.find("TestPlayer").equals(uuid)); }
        }
        try (Accounts a=new Accounts(dir)) {
            Path csv=Files.createDirectory(dir.resolve("import")).resolve("accounts.csv");
            UUID staged=UUID.randomUUID();
            String line=staged+",Candidate,$2y$06$PiQp.CeKpqu5VD028iDKSuwbR/iSYqteilco55yTcsO50db682d2G";
            Files.write(csv,Arrays.asList("uuid,username,password_hash",line),StandardCharsets.UTF_8);
            check(a.migrate(true,"csv").startsWith("No changes"));
            check(a.migrate(false,"csv").contains("eligible=1"));
            check(!a.exists(staged));
            Files.write(csv,new byte[]{10},StandardOpenOption.APPEND);
            check(a.migrate(true,"csv").startsWith("No changes"));
            check(a.migrate(false,"csv").contains("eligible=1"));
            check(a.diagnose(Settings.read(dir)).contains("db=readable key=unused"));
            check(a.migrate(true,"csv").startsWith("Imported"));
            check(a.verify(staged,"Example-User"));
            check(a.verify(uuid,"new-password"));
            a.unregister(uuid);
            check(!a.exists(uuid));
        }
        System.out.println("PASS "+file+" authentication, migration, duplicate registration and password change");
    }

    public static void main(String[] args) throws Exception {
        for (String name:new String[]{"login","l","log","register","reg"}) check(Gate.allowed(name));
        Class.forName("org.sqlite.JDBC");
        GateTest test=new GateTest();
        test.database(false);
        test.database(true);
        test.session();
    }
}
