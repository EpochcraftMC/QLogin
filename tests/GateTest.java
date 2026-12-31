package top.chenray.qlogin;

import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Execute in a temporary working directory with the packaged driver and language files. */
public final class GateTest implements Gate.Player {
    final UUID uuid = UUID.randomUUID();
    final List<String> replies = new ArrayList<>();
    String kicked;
    public UUID qlogin$id() { return uuid; }
    public String qlogin$name() { return "TestPlayer"; }
    public String qlogin$ip() { return "192.0.2.8"; }
    public boolean qlogin$admin() { return true; }
    public void qlogin$say(String s) { replies.add(s); }
    public void qlogin$kick(String s) { kicked=s; }

    static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    void until(Object key,BooleanSupplier done) throws Exception {
        long end=System.nanoTime()+15_000_000_000L;
        do {
            Gate.tick(key,this);
            if (done.getAsBoolean()) return;
            Thread.sleep(10);
        } while (System.nanoTime() < end);
        throw new AssertionError("Timed out. Messages="+replies+" kick="+kicked);
    }

    void checkLocked(Object key) {
        check(Gate.locked(key));
        for (String name:new String[]{"help","say","loginmod","logout","changepassword","loginextra",""}) {
            check(!Gate.allowed(name));
            check(Gate.command(key,name,true));
        }
    }

    void session() throws Exception {
        Object key=new Object();
        checkLocked(key);
        until(key,() -> !replies.isEmpty());
        checkLocked(key);
        check(Gate.command(key,"reg test-registration test-registration",false));
        until(key,() -> !Gate.locked(key));
        check(!Gate.command(key,"help",false));
        check(Gate.command(key,"logout",false));
        checkLocked(key);
        Gate.leave(key);
        checkLocked(key);
        Object next=new Object();
        replies.clear();
        until(next,() -> !replies.isEmpty());
        checkLocked(next);
        check(Gate.command(next,"login test-registration",false));
        until(next,() -> !Gate.locked(next));
        check(!Gate.command(next,"help",false));
        replies.clear();
        check(Gate.command(next,"loginmod reload",false));
        until(next,() -> !replies.isEmpty());
        check(replies.get(0).contains("权限"));
        replies.clear();
        check(Gate.command(next,"loginmod status",true));
        until(next,() -> !replies.isEmpty());
        check(replies.get(0).contains("QLogin"));
        check(Gate.command(next,"logout",false));
        checkLocked(next);
        Gate.leave(next);
        checkLocked(next);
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
            check(a.verify(uuid,"sample"));
            a.success(uuid,"TestPlayer","192.0.2.8");
            check(!a.info(uuid).contains(saved));
            a.change(uuid,"new-password");
            try { a.register(uuid,"Duplicate","ignored","192.0.2.8"); throw new AssertionError(); }
            catch (SQLException expected) { check(a.find("TestPlayer").equals(uuid)); }
        }
        try (Accounts a=new Accounts(dir)) {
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
