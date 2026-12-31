package top.chenray.qlogin;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.*;

/** The game thread owns the player object. Only the worker touches SQLite. */
public final class Gate {
    public interface Player {
        UUID qlogin$id();
        String qlogin$name();
        String qlogin$ip();
        boolean qlogin$admin();
        void qlogin$say(String text);
        void qlogin$kick(String text);
    }

    private static final Logger LOG = Logger.getLogger("QLogin");
    private static final Map<Object, Session> sessions = new ConcurrentHashMap<>();
    private static final Map<String, Attempts> attempts = new HashMap<>();
    private static final ThreadPoolExecutor worker = new ThreadPoolExecutor(1,1,0L,TimeUnit.MILLISECONDS,
        new ArrayBlockingQueue<Runnable>(128), r -> {
            Thread t = new Thread(r,"QLogin SQLite");
            t.setDaemon(true);
            return t;
        });
    private static final Path DIR = Paths.get("config","loginmod");
    private static Accounts db;
    private static volatile Settings config;

    static {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            worker.shutdown();
            try {
                if (worker.awaitTermination(5,TimeUnit.SECONDS) && db != null) db.close();
            } catch (Exception e) { LOG.log(Level.WARNING,"QLogin shutdown",e); }
        }, "QLogin shutdown"));
    }

    private static final class Attempts {
        int count;
        long until;
    }

    private static final class Session {
        final UUID id;
        final String name,ip;
        final AtomicBoolean busy = new AtomicBoolean();
        final Queue<String> replies = new ConcurrentLinkedQueue<>();
        volatile long start = System.nanoTime();
        volatile boolean authenticated,closed;
        volatile String kick;
        volatile String hint;
        volatile int lastHint = -1;

        Session(Player p) {
            id=p.qlogin$id(); name=p.qlogin$name(); ip=p.qlogin$ip();
        }
        void say(String key,Object... args) { replies.add(config.text(key,args)); }
        void logout() {
            authenticated=false;
            start=System.nanoTime();
            lastHint=-1;
            hint="login.registered";
        }
        void fail() {
            authenticated=false;
            kick="QLogin unavailable. Please contact an administrator.";
        }
    }

    private interface Action { void run() throws Exception; }

    private static void submit(Session s, Action task) {
        if (!s.busy.compareAndSet(false,true)) return;
        try {
            worker.execute(() -> {
                try {
                    if (!s.closed && s.kick == null) task.run();
                } catch (Exception e) {
                    s.fail();
                    LOG.log(Level.SEVERE,"QLogin operation failed",e);
                } finally {
                    s.busy.set(false);
                }
            });
        } catch (RejectedExecutionException e) {
            s.fail();
            s.busy.set(false);
        }
    }

    public static boolean locked(Object connection) {
        Session s = sessions.get(connection);
        return s == null || s.closed || s.kick != null || !s.authenticated;
    }

    public static void leave(Object connection) {
        Session s = sessions.remove(connection);
        if (s != null) s.closed=true;
    }

    public static void tick(Object connection,Player p) {
        Session s = sessions.get(connection);
        if (s == null) {
            Session joined = new Session(p);
            sessions.put(connection,joined);
            submit(joined, () -> {
                if (config == null) config=Settings.read(DIR);
                if (db == null) db=new Accounts(DIR);
                if (banned(joined)) return;
                joined.hint=db.exists(joined.id) ? "login.registered" : "login.unregistered";
                joined.say(joined.hint);
            });
            return;
        }
        if (!s.id.equals(p.qlogin$id())) { leave(connection); return; }
        if (s.kick != null) { p.qlogin$kick(s.kick); return; }
        for (String line; (line=s.replies.poll()) != null;) p.qlogin$say(line);
        Settings cfg = config;
        if (s.authenticated || cfg == null || s.hint == null) return;
        int elapsed = (int)((System.nanoTime()-s.start)/1_000_000_000L);
        if (cfg.kick_on_timeout && cfg.login_timeout_seconds>0 && elapsed>=cfg.login_timeout_seconds) {
            s.kick=cfg.text("login.timeout_kick");
            p.qlogin$kick(s.kick);
        } else if (elapsed>0 && elapsed%10==0 && elapsed!=s.lastHint) {
            s.lastHint=elapsed;
            p.qlogin$say(cfg.text(s.hint));
        }
    }

    private static boolean banned(Session s) throws Exception {
        long now=System.currentTimeMillis();
        attempts.values().removeIf(a -> a.until<=now);
        Attempts a=attempts.get(s.ip);
        if (db.banned(s.id) || (a!=null && config.max_login_attempts>0 && a.count>=config.max_login_attempts)) {
            s.kick=config.text("ban.ip_kick");
            return true;
        }
        return false;
    }

    public static boolean allowed(String label) {
        switch (label) {
            case "login": case "log": case "l": case "register": case "reg": return true;
            default: return false;
        }
    }

    public static boolean owns(String label) {
        return allowed(label) || label.equals("logout") || label.equals("changepassword") ||
            label.equals("changepw") || label.equals("cpw") || label.equals("loginmod");
    }

    /** Return true to consume the command, including every non-auth command while locked. */
    public static boolean command(Object connection,String raw,boolean admin) {
        Session s=sessions.get(connection);
        if (s==null || s.closed || s.kick!=null) return true;
        String[] args=raw.split(" +",-1);
        String cmd=args[0].toLowerCase(Locale.ROOT);
        if (!s.authenticated && !allowed(cmd)) {
            if (config!=null && s.replies.size()<3) s.say("command.blocked");
            return true;
        }
        if (!owns(cmd)) return false;
        if (cmd.equals("logout")) {
            s.logout();
            s.say("logout.success");
            s.say("login.registered");
        } else if (s.hint!=null) {
            submit(s, () -> execute(s,cmd,args,admin));
        }
        return true;
    }

    private static void execute(Session s,String cmd,String[] args,boolean admin) throws Exception {
        if (!s.authenticated && !allowed(cmd)) return;
        if (banned(s)) return;
        if (allowed(cmd)) {
            if (s.authenticated) { s.say("login.already"); return; }
            boolean exists=db.exists(s.id);
            if (cmd.equals("register") || cmd.equals("reg")) {
                if (exists) { s.say("register.exists"); return; }
                if (args.length!=3) { s.say("login.unregistered"); return; }
                if (!args[1].equals(args[2])) { s.say("register.password_mismatch"); return; }
                if (!valid(s,args[1])) return;
                db.register(s.id,s.name,args[1],s.ip);
                s.say("register.success",s.name);
            } else {
                if (!exists) { s.say("login.unregistered"); return; }
                if (args.length!=2) { s.say("login.registered"); return; }
                if (!db.verify(s.id,args[1])) {
                    Attempts a=attempts.computeIfAbsent(s.ip,k -> new Attempts());
                    a.until=System.currentTimeMillis()+config.ban_duration_seconds*1000L;
                    a.count++;
                    int limit=config.max_login_attempts;
                    if (limit>0 && a.count>=limit) s.kick=config.text("ban.too_many_attempts");
                    else s.say("login.fail",Math.max(0,limit-a.count));
                    return;
                }
                db.success(s.id,s.name,s.ip);
                s.say("login.success",s.name);
            }
            attempts.remove(s.ip);
            s.authenticated=true;
        } else if (cmd.equals("loginmod")) {
            if (!admin) { s.say("command.denied"); return; }
            admin(s.name,s.replies::add,args);
        } else {
            if (args.length!=3) { s.say("password.usage"); return; }
            if (!valid(s,args[2])) return;
            if (args[1].equals(args[2])) { s.say("password.same"); return; }
            if (!db.verify(s.id,args[1])) { s.say("password.wrong_old"); return; }
            db.change(s.id,args[2]);
            s.say("password.change_success");
        }
    }

    private static boolean valid(Session s,String value) {
        if (config.valid(value)) return true;
        s.say("register.password_length",config.password_min_length,config.password_max_length);
        return false;
    }

    /** Called only by a non-player command source after the platform permission check. */
    public static int console(String arguments) {
        try {
            worker.execute(() -> {
                try {
                    if (config == null) config=Settings.read(DIR);
                    if (db == null) db=new Accounts(DIR);
                    admin("Console",LOG::info,("loginmod "+arguments).trim().split(" +"));
                } catch (Exception e) {
                    LOG.log(Level.SEVERE,"QLogin admin command failed",e);
                }
            });
            return 1;
        } catch (RejectedExecutionException e) {
            LOG.warning("QLogin queue is full");
            return 0;
        }
    }

    private static void admin(String operator,java.util.function.Consumer<String> reply,String[] args) throws Exception {
        if (args.length == 2 && args[1].equals("status")) {
            long loggedIn = sessions.values().stream().filter(item -> item.authenticated && !item.closed).count();
            reply.accept(config.text("admin.status", loggedIn, sessions.size()));
            return;
        }
        if (args.length==2 && args[1].equals("reload")) {
            try { config=Settings.read(DIR); reply.accept(config.text("admin.reload")); }
            catch (Exception e) { reply.accept(config.text("admin.reload_fail")); }
            return;
        }
        if (args.length<3) { reply.accept(config.text("admin.usage")); return; }
        UUID target=db.find(args[2]);
        if (target==null) { reply.accept(config.text("admin.unregister_not_found",args[2])); return; }
        if (args[1].equals("info") && args.length==3) {
            reply.accept(db.info(target));
        } else if (args[1].equals("unregister") && args.length==3) {
            db.unregister(target);
            for (Session other:sessions.values()) {
                if (other.id.equals(target)) other.kick=config.text("kick.unregistered");
            }
            reply.accept(config.text("admin.unregister",args[2]));
        } else if (args[1].equals("resetpassword") && args.length==4) {
            if (!config.valid(args[3])) {
                reply.accept(config.text("register.password_length",config.password_min_length,config.password_max_length));
                return;
            }
            db.change(target,args[3]);
            for (Session other:sessions.values()) {
                if (other.id.equals(target)) {
                    other.logout();
                    other.say("admin.reset_password_notify",operator);
                }
            }
            reply.accept(config.text("admin.reset_password",args[2]));
        } else reply.accept(config.text("admin.usage"));
    }
}
