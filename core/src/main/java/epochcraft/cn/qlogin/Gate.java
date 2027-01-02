package epochcraft.cn.qlogin;

import epochcraft.cn.qlogin.api.Identity;
import epochcraft.cn.qlogin.api.LoginDisplay;
import epochcraft.cn.qlogin.api.LoginEvent;
import epochcraft.cn.qlogin.api.LoginEvent.Method;
import epochcraft.cn.qlogin.api.QLoginApi;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/** One service per server. Only the database worker accesses accounts after startup. */
public final class Gate implements QLoginApi, AutoCloseable {
    private static final Logger LOG = Logger.getLogger(Gate.class.getName());
    private final Path directory;
    private final LongSupplier nanoTime;
    private final Accounts db;
    private final ResetRequest reset;
    private final ReconnectWindow reconnect;
    private final Set<Session> sessions = ConcurrentHashMap.newKeySet();
    private final CopyOnWriteArrayList<Consumer<LoginEvent>> listeners = new CopyOnWriteArrayList<>();
    private final ThreadPoolExecutor worker = executor("QLogin SQLite", 128);
    private final ThreadPoolExecutor mailWorker = executor("QLogin mail", 16);
    private final Throttle throttle = new Throttle();
    private final Mailer mailer;
    private volatile Settings config;
    private volatile boolean closed;
    private boolean migrating;

    private static ThreadPoolExecutor executor(String name, int bound) {
        return new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(bound), runnable -> {
            Thread thread = new Thread(runnable, name);
            thread.setDaemon(true);
            return thread;
        });
    }

    interface Mailer {
        void send(Settings settings, String address, String body) throws IOException;
    }

    public Gate(Path directory) throws IOException, SQLException {
        this(directory, System::nanoTime);
    }

    Gate(Path directory, LongSupplier time) throws IOException, SQLException {
        this(directory, time, Smtp::send);
    }

    Gate(Path directory, LongSupplier time, Mailer mailer) throws IOException, SQLException {
        this.directory = directory;
        this.nanoTime = time;
        this.reconnect = new ReconnectWindow(sessions, time);
        this.mailer = mailer;
        config = Settings.read(directory);
        reset = new ResetRequest(directory);
        db = new Accounts(directory, time);
    }

    @Override public boolean isAuthenticated(UUID id) {
        return sessions.stream().anyMatch(s -> s.id.equals(id) && !s.locked());
    }

    @Override public AutoCloseable onLogin(Consumer<LoginEvent> listener) {
        listeners.add(Objects.requireNonNull(listener));
        return () -> listeners.remove(listener);
    }

    public Session connect(UUID id, String name, String ip) {
        return connect(id, name, ip, Identity.UNVERIFIED);
    }

    /** The host must only assert a verified identity after completing its own handshake. */
    public Session connect(UUID id, String name, String ip, Identity identity) {
        return connect(id, name, ip, identity, null);
    }

    boolean acceptsDirectPeers() {
        Settings policy = config;
        return policy.reconnect_trusted_direct && policy.reconnect_grace_minutes > 0;
    }

    synchronized Session connect(UUID id, String name, String ip, Identity identity, VerifiedPeer proof) {
        if (closed) throw new IllegalStateException("QLogin is closed");
        Objects.requireNonNull(identity);
        Session session;
        synchronized (sessions) {
            VerifiedPeer peer = acceptsDirectPeers() && proof != null && proof.accepts(id, ip, identity) ? proof : null;
            session = new Session(id, name, ip, peer);
            for (Session other : sessions) {
                if (other.id.equals(id)) {
                    // Concurrent connections cannot transfer or issue a grant, in either direction.
                    other.revoked = true;
                    session.revoked = true;
                }
            }
            session.grant = reconnect.take(id, name, peer, nanoTime.getAsLong());
            if (migrating) {
                session.kick = config.text("error.unavailable");
                return session;
            }
            sessions.add(session);
        }
        session.enqueue(() -> session.begin(identity));
        return session;
    }

    private void revokeReconnect(UUID id) {
        synchronized (sessions) {
            reconnect.revoke(id);
            for (Session session : sessions) if (id.equals(session.id)) session.revoked = true;
        }
    }

    private void clearReconnect() {
        synchronized (sessions) {
            reconnect.clear();
            for (Session session : sessions) session.revoked = true;
        }
    }

    /** Trusted console only. Use session.command for players, even operators. */
    public CompletableFuture<String> console(String arguments) {
        if (closed) throw new IllegalStateException("QLogin is closed");
        return CompletableFuture.supplyAsync(() -> {
            try {
                return admin("Console", ("qlogin " + arguments).trim().split(" +"), true);
            } catch (Exception failure) {
                LOG.severe("QLogin console operation failed (" + failure.getClass().getSimpleName() + ")");
                return config.text("error.unavailable");
            }
        }, worker);
    }

    @Override public synchronized void close() throws SQLException {
        if (closed) return;
        closed = true;
        clearReconnect();
        for (Session session : sessions) session.close();
        listeners.clear();
        mailWorker.shutdownNow();
        worker.shutdown();
        boolean interrupted = false;
        try {
            while (!worker.isTerminated()) {
                try { worker.awaitTermination(1, TimeUnit.SECONDS); }
                catch (InterruptedException e) { interrupted = true; }
            }
            reset.close();
            db.close();
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }

    private interface Action { void run() throws Exception; }

    /** Only these labels are consumed by QLogin while locked. None are passed to the server. */
    public static boolean allowed(String label) {
        switch (label) {
            case "login": case "log": case "l": case "register": case "reg": case "recover": return true;
            default: return false;
        }
    }

    public static boolean owns(String label) {
        return allowed(label) || label.equals("logout") || label.equals("changepassword") ||
                label.equals("changepw") || label.equals("cpw") || label.equals("loginmod") ||
                label.equals("qlogin") || label.equals("account");
    }

    /** Include the plugin's own Bukkit namespace when filtering logs and completions. */
    public static boolean ownsInput(String raw) {
        int begin = raw.startsWith("/") ? 1 : 0;
        int end = begin;
        while (end < raw.length() && !Character.isWhitespace(raw.charAt(end))) end++;
        String label = raw.substring(begin, end).toLowerCase(Locale.ROOT);
        return owns(label) || (label.startsWith("qlogin:") && owns(label.substring(7)));
    }

    public static List<String> consoleCompletions(String[] args) {
        return CommandMenu.admin(args, true);
    }

    /** Each live connection has its own state. UUID lookups are never used for enforcement. */
    public final class Session implements AutoCloseable {
        private final UUID id;
        private final String name;
        private final String ip;
        private final VerifiedPeer peer;
        private final Settings policy;
        private volatile boolean revoked;
        private volatile ReconnectWindow.Grant grant;
        private boolean mayIssue;
        private volatile boolean localAccount, totpEnabled, emailLinked;
        private boolean migrationHintShown;
        private final AtomicBoolean busy = new AtomicBoolean();
        private final Queue<String> replies = new ArrayBlockingQueue<>(24);
        private volatile long start = nanoTime.getAsLong();
        private volatile boolean authenticated;
        private volatile long loginEpoch;
        private volatile boolean disconnected;
        private volatile String kick;
        private volatile String hint;
        private volatile LoginEvent pending;
        private volatile Method awaitingCode;
        private volatile String setupKey;
        private volatile long setupUntil;
        private volatile Challenge challenge;
        private volatile long lastHint = -1;
        private long lastDisplay = -1;
        private String lastScreen = "";
        private boolean displaying;

        private Session(UUID id, String name, String ip, VerifiedPeer peer) {
            this.peer = peer;
            this.policy = config;
            this.id = Objects.requireNonNull(id, "id");
            this.name = Objects.requireNonNull(name, "name");
            this.ip = Objects.requireNonNull(ip, "ip");
        }

        private void begin(Identity identity) throws SQLException {
            db.discardPreview();
            if (banned()) return;
            if (config.require_verified_identity && identity != Identity.ONLINE_MODE && identity != Identity.FLOODGATE) {
                kick = config.text("identity.required");
                return;
            }
            boolean exists = db.exists(id);
            if (!exists && db.hasName(name)) {
                kick = config.text("identity.conflict");
                return;
            }
            if (exists && grantValid() && id.equals(db.find(name))) {
                firstFactor(Method.RECONNECT);
                return;
            }
            grant = null;
            if (identity == Identity.ONLINE_MODE && config.premium_auto_login) firstFactor(Method.ONLINE_MODE);
            else if (identity == Identity.FLOODGATE && config.floodgate_auto_login) firstFactor(Method.FLOODGATE);
            else {
                hint = exists ? "login.registered" : "login.unregistered";
                say(hint);
            }
        }

        private boolean inactive() { return closed || disconnected || kick != null; }

        /** Check before chat, commands, movement, inventory actions and interactions. */
        public boolean locked() { return inactive() || !authenticated; }

        private boolean grantValid() {
            ReconnectWindow.Grant current = grant;
            return current != null && !revoked && policy == config && current.current(nanoTime.getAsLong());
        }

        @Override public void close() { end(false); }

        /** Only the server adapter may signal an observed transport timeout. Never infer it from chat or kick text. */
        public void closeAfterTimeout() { end(true); }

        private synchronized void end(boolean timedOut) {
            if (disconnected) return;
            synchronized (sessions) {
                if (timedOut && !locked() && !busy.get() && !revoked && mayIssue && peer != null && policy == config) {
                    reconnect.issue(peer, name, nanoTime.getAsLong(), policy.reconnect_grace_minutes);
                }
                disconnected = true;
                grant = null;
                sessions.remove(this);
            }
            resetSecrets();
            replies.clear();
        }

        private void resetSecrets() {
            pending = null;
            awaitingCode = null;
            challenge = null;
            setupKey = null;
        }

        private void say(String key, Object... args) {
            if (!disconnected) replies.offer(config.text(key, args));
        }

        private synchronized void logout() {
            loginEpoch++;
            revokeReconnect(id);
            authenticated = false;
            grant = null;
            mayIssue = false;
            resetSecrets();
            replies.clear();
            start = nanoTime.getAsLong();
            lastHint = -1;
            hint = "login.registered";
        }

        private void enqueue(Action action) {
            try {
                worker.execute(() -> {
                    try {
                        if (!inactive()) action.run();
                    } catch (Exception failure) {
                        kick = config.text("error.unavailable");
                        LOG.severe("QLogin operation failed (" + failure.getClass().getSimpleName() + ")");
                    }
                });
            } catch (RejectedExecutionException failure) {
                kick = config.text("error.unavailable");
                busy.set(false);
            }
        }

        private synchronized LoginEvent commitLogin() {
            if (busy.get() || inactive()) return null;
            if (awaitingCode == Method.RECONNECT && !grantValid()) restartLogin();
            if (pending == null) return null;
            synchronized (sessions) {
                LoginEvent event = pending;
                if (event == null || inactive()) return null;
                if (event.getMethod() == Method.RECONNECT && !grantValid()) {
                    restartLogin();
                    return null;
                }
                pending = null;
                grant = null;
                mayIssue = event.getMethod() == Method.PASSWORD || event.getMethod() == Method.REGISTRATION;
                authenticated = true;
                hint = null;
                say(event.getMethod() == Method.REGISTRATION ? "register.success" : "login.success", name);
                return event;
            }
        }

        private void restartLogin() {
            grant = null;
            resetSecrets();
            replies.clear();
            hint = "login.registered";
            say(hint);
        }

        public void tick(Consumer<String> send, Consumer<String> disconnect) {
            tick(send, disconnect, (title, subtitle, bar) -> {});
        }

        /** Call once per host tick. No callbacks or game access occur on the SQLite or SMTP worker. */
        public void tick(Consumer<String> send, Consumer<String> disconnect, LoginDisplay display) {
            if (closed || disconnected) return;
            Settings cfg = config;
            long elapsed = TimeUnit.NANOSECONDS.toSeconds(nanoTime.getAsLong() - start);
            boolean timed = cfg.kick_on_timeout && cfg.login_timeout_seconds > 0;
            if (kick == null && !authenticated && timed && elapsed >= cfg.login_timeout_seconds) {
                kick = cfg.text("login.timeout_kick");
            }
            if (kick != null) {
                close();
                disconnect.accept(kick);
                return;
            }
            LoginEvent event = commitLogin();
            if (event != null) {
                if (cfg.show_title || cfg.show_action_bar) {
                    display.show(cfg.show_title ? cfg.text("ui.success") : "",
                            cfg.show_title ? cfg.text("ui.welcome", name) : "", "");
                }
                displaying = false;
                lastScreen = "";
                for (Consumer<LoginEvent> listener : listeners) {
                    try { listener.accept(event); }
                    catch (RuntimeException | LinkageError e) { LOG.log(Level.WARNING, "QLogin listener failed", e); }
                }
            }
            for (String line; (line = replies.poll()) != null;) send.accept(line);
            String currentHint = hint;
            if (authenticated || currentHint == null) return;
            if (cfg.reminder_seconds > 0 && elapsed > 0 && elapsed % cfg.reminder_seconds == 0 && elapsed != lastHint) {
                lastHint = elapsed;
                send.accept(cfg.text(currentHint));
            }
            if (elapsed == lastDisplay && lastScreen.equals(currentHint)) return;
            lastDisplay = elapsed;
            lastScreen = currentHint;
            if (!cfg.show_title && !cfg.show_action_bar) {
                if (displaying) display.show("", "", "");
                displaying = false;
                return;
            }
            String screen = currentHint.equals("login.unregistered") ? "register" :
                    currentHint.equals("totp.prompt") ? "totp" : "login";
            long left = cfg.login_timeout_seconds - elapsed;
            String bar = timed ? cfg.text(left <= 10 ? "ui.urgent" : "ui.countdown", left) : cfg.text("ui.waiting");
            if (timed && cfg.show_countdown_bar) {
                int filled = (int) Math.min(12, Math.max(0, (left * 12 + cfg.login_timeout_seconds - 1) / cfg.login_timeout_seconds));
                String meter = "▌▌▌▌▌▌▌▌▌▌▌▌";
                bar = (left <= 10 ? "§c" : "§3") + meter.substring(0, filled) + "§8" + meter.substring(filled) + "  §r" + bar;
            }
            display.show(cfg.show_title ? cfg.text("ui." + screen) : "",
                    cfg.show_title ? cfg.text("ui." + screen + "_hint") : "", cfg.show_action_bar ? bar : "");
            displaying = true;
        }

        /** True consumes or blocks the command. Only false may continue through host dispatch. */
        public boolean command(String raw, boolean admin) {
            if (inactive()) return true;
            long epoch = loginEpoch;
            String line = raw.startsWith("/") ? raw.substring(1) : raw;
            String[] args = line.split(" +", -1);
            String cmd = args[0].toLowerCase(Locale.ROOT);
            if (!authenticated && !allowed(cmd)) {
                commandBlocked();
                return true;
            }
            // Resolve only our own namespace, after the exact pre-login whitelist check.
            final String action = cmd.startsWith("qlogin:") ? cmd.substring(7) : cmd;
            if (!owns(action)) return locked() || ownsInput(raw);
            if (line.length() > 1024 || line.indexOf('\n') >= 0 || line.indexOf('\r') >= 0) return true;
            if (AccountCommand.logout(action, args)) {
                logout();
                say("logout.success");
                say("login.registered");
            } else if (pending == null && busy.compareAndSet(false, true)) {
                enqueue(() -> {
                    try { if (pending == null && loginEpoch == epoch) execute(action, args, admin); }
                    finally { busy.set(false); }
                });
            }
            return true;
        }

        /** A legacy host may cancel another command before its text reaches the account dispatcher. */
        void commandBlocked() {
            if (!inactive() && !authenticated && replies.size() < 3) say("command.blocked");
        }

        private boolean banned() throws SQLException {
            if (db.banned(id) || throttle.banned(id, ip, nanoTime.getAsLong(), config.max_login_attempts)) {
                kick = config.text("ban.ip_kick");
                return true;
            }
            return false;
        }

        private void fail() {
            int limit = config.max_login_attempts;
            if (limit == 0) {
                say("login.fail_unlimited");
                return;
            }
            int count = throttle.fail(id, ip, nanoTime.getAsLong(), config.ban_duration_seconds);
            if (count >= limit) kick = config.text("ban.too_many_attempts");
            else say("login.fail", limit - count);
        }

        private void execute(String cmd, String[] args, boolean operator) throws SQLException {
            if ((!authenticated && !allowed(cmd)) || banned()) return;
            if (cmd.equals("recover")) {
                recover(args);
            } else if (cmd.equals("register") || cmd.equals("reg")) {
                register(args);
            } else if (allowed(cmd)) {
                if (authenticated) say("login.already");
                else login(args);
            } else if (cmd.equals("qlogin") || cmd.equals("loginmod")) {
                if (operator) replies.offer(admin(name, args, false));
                else say("command.denied");
            } else {
                account(AccountCommand.parse(cmd, args));
            }
        }

        private boolean valid(String value) {
            if (config.valid(value)) return true;
            say("register.password_length", config.password_min_length, config.password_max_length);
            return false;
        }

        private void register(String[] args) throws SQLException {
            if (db.exists(id) || db.hasName(name)) say("register.exists");
            else if (args.length != 3) say("login.unregistered");
            else if (!args[1].equals(args[2])) say("register.password_mismatch");
            else if (valid(args[1])) {
                db.register(id, name, args[1], ip);
                localAccount = true;
                if (!authenticated) finish(Method.REGISTRATION, false);
                else say("register.success", name);
            }
        }

        private void login(String[] args) throws SQLException {
            Method method = awaitingCode;
            if (method != null) {
                if (method == Method.RECONNECT && !grantValid()) { restartLogin(); return; }
                if (args.length != 2) say("totp.prompt");
                else if (db.consumeCode(id, args[1], System.currentTimeMillis())) finish(method, true);
                else fail();
            } else if (!db.exists(id)) say("login.unregistered");
            else if (args.length != 2) say("login.registered");
            else if (db.verify(id, args[1])) firstFactor(Method.PASSWORD);
            else fail();
        }

        private void firstFactor(Method method) throws SQLException {
            if (db.factor(id, "totp") != null) {
                awaitingCode = method;
                hint = "totp.prompt";
                say(hint);
            } else {
                finish(method, false);
            }
        }

        private void finish(Method method, boolean secondFactor) throws SQLException {
            if (inactive()) return;
            if (method == Method.RECONNECT && !grantValid()) { restartLogin(); return; }
            localAccount = db.exists(id);
            totpEnabled = secondFactor;
            emailLinked = localAccount && db.emailLinked(id);
            if (method != Method.REGISTRATION && localAccount) db.success(id, name, ip);
            throttle.success(id);
            resetSecrets();
            pending = new LoginEvent(id, name, method, secondFactor);
        }

        private boolean confirmPassword(String password) throws SQLException {
            boolean confirmed = db.verify(id, password);
            if (locked()) return false;
            if (confirmed) return true;
            fail();
            return false;
        }

        private void invalidateOthers() {
            revokeReconnect(id);
            reset.revoke(id);
            for (Session other : sessions) {
                if (other != this && other.id.equals(id)) other.kick = config.text("account.changed");
            }
        }

        private List<String> menu() {
            long now = nanoTime.getAsLong();
            Challenge mail = challenge;
            return CommandMenu.actions(localAccount, totpEnabled, emailLinked,
                    setupKey != null && now - setupUntil < 0,
                    mail != null && mail.sent && !mail.recovery && now - mail.until < 0 && mail.remaining > 0, config);
        }

        /** Host completion callback. Only safe literal labels leave this connection. */
        public List<String> complete(String root, String[] args, boolean admin) {
            if (locked()) return Collections.emptyList();
            String label = root.toLowerCase(Locale.ROOT);
            if (label.startsWith("qlogin:")) label = label.substring(7);
            if (label.equals("account")) return CommandMenu.complete(menu(), args);
            if (admin && (label.equals("qlogin") || label.equals("loginmod"))) return CommandMenu.admin(args, false);
            return Collections.emptyList();
        }

        private void hint(AccountCommand command) {
            if (command.legacy && !migrationHintShown && !locked()) {
                migrationHintShown = true;
                say("menu.hint");
            }
        }

        // Never hold a host-tick lock across password verification, random generation or network I/O.
        private synchronized void offerSetup(AccountCommand command, String key, long until) {
            if (locked()) return;
            setupUntil = until;
            setupKey = key;
            hint(command);
            say("totp.setup", key);
        }

        private synchronized void discardChallenges() {
            if (setupKey != null || challenge != null) replies.clear();
            setupKey = null;
            challenge = null;
        }

        private void account(AccountCommand command) throws SQLException {
            if (command.action == AccountCommand.Action.HELP) {
                if (!localAccount) say("login.unregistered");
                replies.offer(CommandMenu.describe(config, menu()));
                return;
            }
            if (!db.exists(id)) { say("login.unregistered"); return; }
            String first = command.first, second = command.second;
            switch (command.action) {
                case STATUS:
                    say("account.status", db.emailLinked(id), db.factor(id, "totp") != null);
                    return;
                case PASSWORD:
                    if (first.equals(second)) say("password.same");
                    else if (valid(second) && confirmPassword(first)) {
                        db.change(id, second);
                        invalidateOthers();
                        resetSecrets();
                        hint(command);
                        say("password.change_success");
                    }
                    return;
                case TOTP_SETUP:
                    if (!config.totp_enrollment) break;
                    if (db.factor(id, "totp") != null) say("totp.exists");
                    else if (confirmPassword(first)) {
                        offerSetup(command, Totp.generate(), nanoTime.getAsLong() + TimeUnit.MINUTES.toNanos(5));
                    }
                    return;
                case TOTP_CONFIRM:
                    if (!config.totp_enrollment) break;
                    String key = setupKey;
                    if (key == null || nanoTime.getAsLong() - setupUntil >= 0 || db.factor(id, "totp") != null) {
                        say("totp.expired");
                        return;
                    }
                    long step = Totp.match(key, first, System.currentTimeMillis());
                    if (step < 0) { fail(); return; }
                    db.setFactor(id, "totp", key, step);
                    totpEnabled = true;
                    setupKey = null;
                    invalidateOthers();
                    hint(command);
                    say("totp.enabled");
                    return;
                case TOTP_DISABLE:
                    if (confirmPassword(first)) {
                        if (!db.consumeCode(id, second, System.currentTimeMillis())) { fail(); return; }
                        db.setFactor(id, "totp", null, -1);
                        totpEnabled = false;
                        invalidateOthers();
                        hint(command);
                        say("totp.disabled");
                    }
                    return;
                case EMAIL_BIND:
                    if (!config.email_enabled) break;
                    if (!Smtp.address(first)) say("email.invalid");
                    else if (confirmPassword(second)) deliver(first, false);
                    return;
                case EMAIL_VERIFY:
                    if (!config.email_enabled) break;
                    Challenge proof = consume(first, false);
                    if (proof != null) {
                        db.setFactor(id, "email", proof.address, -1);
                        emailLinked = true;
                        invalidateOthers();
                        hint(command);
                        say("email.verified");
                    }
                    return;
                case EMAIL_UNBIND:
                    if (confirmPassword(first)) {
                        db.setFactor(id, "email", null, -1);
                        emailLinked = false;
                        challenge = null;
                        invalidateOthers();
                        hint(command);
                        say("email.removed");
                    }
                    return;
                default: break;
            }
            replies.offer(CommandMenu.describe(config, menu()));
        }

        private void recover(String[] args) throws SQLException {
            if (authenticated || !config.email_enabled) { say("email.unavailable"); return; }
            if (args.length == 1) {
                String address = db.factor(id, "email");
                if (address == null) say("email.sent");
                else deliver(address, true);
            } else if (args.length == 4) {
                if (!args[2].equals(args[3])) say("register.password_mismatch");
                else if (valid(args[2]) && consume(args[1], true) != null) {
                    db.change(id, args[2]);
                    invalidateOthers();
                    resetSecrets();
                    hint = "login.registered";
                    say("email.reset");
                }
            } else say("email.usage");
        }

        private void deliver(String address, boolean recovery) {
            Settings settings = config;
            long now = nanoTime.getAsLong();
            if (!throttle.mail(id, ip, address, now, settings.email_cooldown_seconds)) {
                say("email.cooldown");
                return;
            }
            Challenge next = new Challenge(address, recovery, now, settings.email_code_seconds);
            synchronized (this) {
                if (inactive() || authenticated == recovery) return;
                challenge = next;
            }
            String body = settings.text(recovery ? "email.recovery_body" : "email.bind_body",
                    next.code, settings.email_code_seconds);
            try {
                mailWorker.execute(() -> {
                    if (inactive() || challenge != next) return;
                    try {
                        mailer.send(settings, address, body);
                        synchronized (this) {
                            if (inactive() || challenge != next || nanoTime.getAsLong() - next.until >= 0) return;
                            next.sent = true;
                            say(recovery ? "email.sent" : "email.confirm");
                        }
                    } catch (IOException | RuntimeException error) {
                        if (challenge == next) say("email.unavailable");
                        LOG.warning("QLogin email could not be sent. Check TLS, SMTP credentials and network access.");
                    }
                });
            } catch (RejectedExecutionException full) {
                challenge = null;
                say("email.unavailable");
            }
        }

        private Challenge consume(String code, boolean recovery) {
            Challenge proof = challenge;
            if (proof == null || proof.recovery != recovery || !proof.sent ||
                    nanoTime.getAsLong() - proof.until >= 0 || proof.remaining <= 0) {
                say("email.invalid_code");
                return null;
            }
            if (!Totp.equal(proof.code, code)) {
                proof.remaining--;
                fail();
                return null;
            }
            challenge = null;
            return proof;
        }
    }

    private String admin(String operator, String[] args, boolean console) throws SQLException {
        if (args.length > 1) args[1] = args[1].toLowerCase(Locale.ROOT);
        if (args.length == 2 && args[1].equals("status")) {
            long loggedIn = sessions.stream().filter(s -> !s.locked()).count();
            return config.text("admin.status", loggedIn, sessions.size());
        }
        if (args.length == 2 && args[1].equals("doctor")) {
            return db.diagnose(config) + " " + (acceptsDirectPeers()
                    ? config.text("admin.reconnect", config.reconnect_grace_minutes) : config.text("admin.reconnect_off"));
        }
        if (args.length == 2 && args[1].equals("reload")) {
            try {
                Settings next = Settings.read(directory);
                synchronized (sessions) {
                    config = next;
                    clearReconnect();
                }
                for (Session session : sessions) session.discardChallenges();
                reset.close();
                db.discardPreview();
                return config.text("admin.reload");
            } catch (IOException e) { return config.text("admin.reload_fail"); }
        }
        if (args.length == 4 && args[1].equals("migrate") && console &&
                (args[2].equals("preview") || args[2].equals("apply"))) {
            synchronized (sessions) {
                if (!sessions.isEmpty()) {
                    db.discardPreview();
                    return config.text("admin.empty");
                }
                migrating = true;
            }
            if (args[2].equals("apply")) clearReconnect();
            try { return db.migrate(args[2].equals("apply"), args[3]); }
            catch (IOException | SQLException | RuntimeException e) { return config.text("admin.migration_failed"); }
            finally {
                synchronized (sessions) { migrating = false; }
            }
        }
        if (args.length >= 2 && (args[1].equalsIgnoreCase("reset") || args[1].equalsIgnoreCase("resetpassword"))) {
            return resetPassword(operator, args, console);
        }
        // Never echo an arbitrary positional argument or look up a target for a denied action.
        if (args.length != 3 || !args[2].matches("[A-Za-z0-9_.-]{1,32}") ||
                !(args[1].equals("info") || args[1].equals("lock") || args[1].equals("unregister")
                        || (console && args[1].equals("clear2fa")))) return CommandMenu.help(config, console);
        UUID target = db.find(args[2]);
        if (target == null) return config.text("admin.unregister_not_found", args[2]);
        if (args[1].equals("info") && args.length == 3) return db.info(target);
        if (args[1].equals("lock") && args.length == 3) {
            revokeReconnect(target);
            reset.revoke(target);
            for (Session other : sessions) if (other.id.equals(target)) other.logout();
            return config.text("admin.lock", args[2]);
        }
        if (args[1].equals("clear2fa") && args.length == 3 && console) {
            revokeReconnect(target);
            reset.revoke(target);
            db.setFactor(target, "totp", null, -1);
            for (Session other : sessions) if (other.id.equals(target)) other.kick = config.text("account.changed");
            return config.text("admin.cleared", args[2]);
        }
        if (args[1].equals("unregister") && args.length == 3) {
            revokeReconnect(target);
            reset.revoke(target);
            db.unregister(target);
            for (Session other : sessions) if (other.id.equals(target)) other.kick = config.text("kick.unregistered");
            return config.text("admin.unregister", args[2]);
        }
        return CommandMenu.help(config, console);
    }

    private String resetPassword(String operator, String[] args, boolean console) {
        // Never forward, echo or audit arbitrary command arguments, even on the old aliases.
        if (!console || args.length != 3 || !args[2].matches("[A-Za-z0-9_.-]{1,32}")) {
            LOG.info("Password reset operator=" + auditName(operator) + " target=- result=denied");
            return config.text("admin.reset_console");
        }
        String name = args[2];
        ResetRequest.Result result = ResetRequest.Result.REJECTED;
        try {
            UUID id = db.find(name);
            if (id != null) {
                revokeReconnect(id);
                result = reset.handle(db, config, id, name, nanoTime.getAsLong());
                if (result == ResetRequest.Result.CHANGED) {
                    for (Session session : sessions) {
                        if (id.equals(session.id)) session.kick = config.text("account.changed");
                    }
                }
            }
        } catch (IOException | SQLException | RuntimeException failed) {
            result = ResetRequest.Result.REJECTED;
        }
        LOG.info("Password reset operator=Console target=" + name + " result=" + result);
        switch (result) {
            case CHANGED: return config.text("admin.reset_password", name);
            case PREPARED: case WAITING: return config.text("admin.reset_pending", name);
            default: return config.text("admin.reset_rejected");
        }
    }

    private static String auditName(String name) {
        return name.matches("[A-Za-z0-9_.-]{1,32}") ? name : "-";
    }
}
