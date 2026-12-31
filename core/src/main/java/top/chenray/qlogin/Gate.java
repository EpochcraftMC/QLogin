package top.chenray.qlogin;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * One authentication service per data directory. After startup, only the worker
 * uses SQLite. The host owns the connections and delivers messages on its thread.
 */
public final class Gate implements AutoCloseable {
    private static final Logger LOG = Logger.getLogger(Gate.class.getName());

    private final Path directory;
    private final LongSupplier nanoTime;
    private final Accounts db;
    private final Set<Session> sessions = ConcurrentHashMap.newKeySet();
    private final Map<String, Attempts> attempts = new HashMap<>();
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(128), runnable -> {
                Thread thread = new Thread(runnable, "QLogin SQLite");
                thread.setDaemon(true);
                return thread;
            });
    private volatile Settings config;
    private volatile boolean closed;

    /** Opens the settings and database. Refuses to guess if both legacy databases exist. */
    public Gate(Path directory) throws IOException, SQLException {
        this(directory, System::nanoTime);
    }

    Gate(Path directory, LongSupplier nanoTime) throws IOException, SQLException {
        this.directory = directory;
        this.nanoTime = nanoTime;
        config = Settings.read(directory);
        db = new Accounts(directory);
    }

    /** Create a fresh session for every connection, including reconnects by the same account. */
    public synchronized Session connect(UUID id, String name, String ip) {
        if (closed) throw new IllegalStateException("QLogin is closed");
        Session session = new Session(id, name, ip);
        sessions.add(session);
        session.enqueue(() -> {
            if (session.banned()) return;
            session.hint = db.exists(id) ? "login.registered" : "login.unregistered";
            session.say(session.hint);
        });
        return session;
    }

    /** Run a trusted, permission-checked console command without the loginmod prefix. */
    public Future<String> console(String arguments) {
        if (closed) throw new IllegalStateException("QLogin is closed");
        return worker.submit(() -> admin("Console", ("loginmod " + arguments).trim().split(" +")));
    }

    /** Lock all connections and drain the worker before closing the database. */
    @Override
    public synchronized void close() throws SQLException {
        if (closed) return;
        closed = true;
        sessions.clear();
        worker.shutdown();
        boolean interrupted = false;
        try {
            while (!worker.isTerminated()) {
                try {
                    worker.awaitTermination(Long.MAX_VALUE, TimeUnit.NANOSECONDS);
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
            db.close();
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }

    private static final class Attempts {
        int count;
        long until;
    }

    private interface Action {
        void run() throws SQLException;
    }

    /** The only command names available before authentication, including for administrators. */
    public static boolean allowed(String label) {
        switch (label) {
            case "login": case "log": case "l": case "register": case "reg":
                return true;
            default:
                return false;
        }
    }

    private static boolean owns(String label) {
        return allowed(label) || label.equals("logout") || label.equals("changepassword") ||
                label.equals("changepw") || label.equals("cpw") || label.equals("loginmod");
    }

    /** A connection-scoped authentication state. Call close on disconnect. */
    public final class Session implements AutoCloseable {
        private final UUID id;
        private final String name;
        private final String ip;
        private final AtomicBoolean busy = new AtomicBoolean();
        private final Queue<String> replies = new ArrayBlockingQueue<>(16);
        private volatile long start = nanoTime.getAsLong();
        private volatile boolean authenticated;
        private volatile boolean disconnected;
        private volatile String kick;
        private volatile String hint;
        private volatile long lastHint = -1;

        private Session(UUID id, String name, String ip) {
            this.id = Objects.requireNonNull(id, "id");
            this.name = Objects.requireNonNull(name, "name");
            this.ip = Objects.requireNonNull(ip, "ip");
        }

        private boolean inactive() {
            return closed || disconnected || kick != null;
        }

        /** Check before allowing chat, movement or any other protected action. */
        public boolean locked() {
            return inactive() || !authenticated;
        }

        @Override
        public void close() {
            disconnected = true;
            sessions.remove(this);
        }

        private void say(String key, Object... args) {
            replies.offer(config.text(key, args));
        }

        private void logout() {
            start = nanoTime.getAsLong();
            lastHint = -1;
            hint = "login.registered";
            authenticated = false;
        }

        private void enqueue(Action action) {
            try {
                worker.execute(() -> {
                    try {
                        if (!inactive()) action.run();
                    } catch (Exception e) {
                        kick = config.text("error.unavailable");
                        LOG.log(Level.SEVERE, "QLogin operation failed", e);
                    }
                });
            } catch (RejectedExecutionException e) {
                kick = config.text("error.unavailable");
                busy.set(false);
            }
        }

        /** Call regularly on the host thread. Both callbacks run on the calling thread. */
        public void tick(Consumer<String> send, Consumer<String> disconnect) {
            if (closed || disconnected) return;
            Settings cfg = config;
            long elapsed = TimeUnit.NANOSECONDS.toSeconds(nanoTime.getAsLong() - start);
            if (kick == null && !authenticated && cfg.kick_on_timeout && cfg.login_timeout_seconds > 0
                    && elapsed >= cfg.login_timeout_seconds) {
                kick = cfg.text("login.timeout_kick");
            }
            if (kick != null) {
                close();
                disconnect.accept(kick);
                return;
            }
            if (busy.get()) return;
            for (String line; (line = replies.poll()) != null;) send.accept(line);
            if (!authenticated && hint != null && elapsed > 0 && elapsed % 10 == 0 && elapsed != lastHint) {
                lastHint = elapsed;
                send.accept(cfg.text(hint));
            }
        }

        /**
         * Pass every player command here before host dispatch. A true result means
         * consumed or blocked. Supply administrator rights from the host, never from input.
         */
        public boolean command(String raw, boolean admin) {
            if (inactive()) return true;
            String line = raw.startsWith("/") ? raw.substring(1) : raw;
            String[] args = line.split(" +", -1);
            String cmd = args[0].toLowerCase(Locale.ROOT);
            if (!authenticated && !allowed(cmd)) {
                if (replies.size() < 3) say("command.blocked");
                return true;
            }
            if (!owns(cmd)) return locked();
            if (cmd.equals("logout")) {
                logout();
                say("logout.success");
                say("login.registered");
            } else if (busy.compareAndSet(false, true)) {
                // Initialization is already ahead of this command on the same worker.
                enqueue(() -> {
                    try {
                        execute(cmd, args, admin);
                    } finally {
                        busy.set(false);
                    }
                });
            }
            return true;
        }

        private boolean banned() throws SQLException {
            long now = nanoTime.getAsLong();
            attempts.values().removeIf(a -> now - a.until >= 0);
            Attempts a = attempts.get(ip);
            if (db.banned(id) || (a != null && config.max_login_attempts > 0
                    && a.count >= config.max_login_attempts)) {
                kick = config.text("ban.ip_kick");
                return true;
            }
            return false;
        }

        private void execute(String cmd, String[] args, boolean admin) throws SQLException {
            if (!authenticated && !allowed(cmd)) return;
            if (banned()) return;
            if (allowed(cmd)) {
                if (authenticated) {
                    say("login.already");
                } else if (cmd.equals("register") || cmd.equals("reg")) {
                    register(args);
                } else {
                    login(args);
                }
            } else if (cmd.equals("loginmod")) {
                if (admin) replies.offer(admin(name, args));
                else say("command.denied");
            } else {
                changePassword(args);
            }
        }

        private boolean valid(String value) {
            if (config.valid(value)) return true;
            say("register.password_length", config.password_min_length, config.password_max_length);
            return false;
        }

        private void register(String[] args) throws SQLException {
            if (db.exists(id)) {
                say("register.exists");
            } else if (args.length != 3) {
                say("login.unregistered");
            } else if (!args[1].equals(args[2])) {
                say("register.password_mismatch");
            } else if (valid(args[1])) {
                db.register(id, name, args[1], ip);
                attempts.remove(ip);
                authenticated = true;
                say("register.success", name);
            }
        }

        private void login(String[] args) throws SQLException {
            if (!db.exists(id)) {
                say("login.unregistered");
            } else if (args.length != 2) {
                say("login.registered");
            } else if (db.verify(id, args[1])) {
                db.success(id, name, ip);
                attempts.remove(ip);
                authenticated = true;
                say("login.success", name);
            } else {
                int limit = config.max_login_attempts;
                if (limit == 0) {
                    say("login.fail_unlimited");
                    return;
                }
                Attempts a = attempts.computeIfAbsent(ip, key -> new Attempts());
                a.until = nanoTime.getAsLong() + TimeUnit.SECONDS.toNanos(config.ban_duration_seconds);
                if (++a.count >= limit) kick = config.text("ban.too_many_attempts");
                else say("login.fail", limit - a.count);
            }
        }

        private void changePassword(String[] args) throws SQLException {
            if (args.length != 3) {
                say("password.usage");
            } else if (valid(args[2])) {
                if (args[1].equals(args[2])) {
                    say("password.same");
                } else if (!db.verify(id, args[1])) {
                    say("password.wrong_old");
                } else {
                    db.change(id, args[2]);
                    say("password.change_success");
                }
            }
        }
    }

    private String admin(String operator, String[] args) throws SQLException {
        if (args.length == 2 && args[1].equals("status")) {
            long loggedIn = sessions.stream().filter(s -> !s.locked()).count();
            return config.text("admin.status", loggedIn, sessions.size());
        }
        if (args.length == 2 && args[1].equals("reload")) {
            try {
                config = Settings.read(directory);
                return config.text("admin.reload");
            } catch (IOException e) {
                return config.text("admin.reload_fail");
            }
        }
        if (args.length < 3) return config.text("admin.usage");
        UUID target = db.find(args[2]);
        if (target == null) return config.text("admin.unregister_not_found", args[2]);
        if (args[1].equals("info") && args.length == 3) {
            return db.info(target);
        }
        if (args[1].equals("unregister") && args.length == 3) {
            db.unregister(target);
            for (Session other : sessions) {
                if (other.id.equals(target)) other.kick = config.text("kick.unregistered");
            }
            return config.text("admin.unregister", args[2]);
        }
        if (args[1].equals("resetpassword") && args.length == 4) {
            if (!config.valid(args[3])) {
                return config.text("register.password_length", config.password_min_length, config.password_max_length);
            }
            db.change(target, args[3]);
            for (Session other : sessions) {
                if (other.id.equals(target)) {
                    other.logout();
                    other.say("admin.reset_password_notify", operator);
                }
            }
            return config.text("admin.reset_password", args[2]);
        }
        return config.text("admin.usage");
    }
}
