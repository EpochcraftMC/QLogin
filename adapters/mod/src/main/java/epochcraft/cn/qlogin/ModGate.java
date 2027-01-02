package epochcraft.cn.qlogin;

import epochcraft.cn.qlogin.api.LoginEvent;
import epochcraft.cn.qlogin.api.QLoginApi;

import java.nio.file.Paths;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Mod host for both the packet mixins and the older Forge event adapter. */
public final class ModGate {
    public interface PeerSource {
        java.net.SocketAddress qlogin$peer();
    }

    public interface Player {
        UUID qlogin$id();
        String qlogin$name();
        String qlogin$ip();
        boolean qlogin$admin();
        boolean qlogin$online();
        /** Called on the game thread while locked. False prevents the pending login from committing. */
        boolean qlogin$detach();
        void qlogin$say(String text);
        void qlogin$kick(String text);
        void qlogin$display(String title, String subtitle, String actionBar);
    }

    private static final Logger LOG = Logger.getLogger("QLogin");
    private static final Map<Object, Connection> SESSIONS = new ConcurrentHashMap<>();
    private static final CopyOnWriteArrayList<Consumer<LoginEvent>> LISTENERS = new CopyOnWriteArrayList<>();
    private static final QLoginApi API = new QLoginApi() {
        @Override public boolean isAuthenticated(UUID id) {
            Gate gate = READY.getNow(null);
            return gate != null && gate.isAuthenticated(id);
        }
        @Override public AutoCloseable onLogin(Consumer<LoginEvent> listener) {
            LISTENERS.add(java.util.Objects.requireNonNull(listener));
            return () -> LISTENERS.remove(listener);
        }
    };
    private static final CompletableFuture<Gate> READY = new CompletableFuture<>();

    static {
        Thread init = new Thread(() -> {
            try {
                Gate gate = new Gate(Paths.get("config", "loginmod"));
                gate.onLogin(event -> {
                    for (Consumer<LoginEvent> listener : LISTENERS) {
                        try { listener.accept(event); }
                        catch (RuntimeException | LinkageError failure) {
                            LOG.log(Level.WARNING, "QLogin listener failed", failure);
                        }
                    }
                });
                READY.complete(gate);
            } catch (Exception | LinkageError failure) {
                LOG.log(Level.SEVERE, "Authentication unavailable. Check config/loginmod before restarting.", failure);
                READY.complete(null);
            }
        }, "QLogin startup");
        init.setDaemon(true);
        init.start();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                Gate gate = READY.getNow(null);
                if (gate != null) gate.close();
            } catch (Exception e) { LOG.log(Level.WARNING, "QLogin shutdown failed", e); }
        }, "QLogin shutdown"));
    }

    private ModGate() {}

    public static QLoginApi api() { return API; }

    private static final class Connection {
        final UUID id;
        final Gate.Session session;
        Connection(Object key, Player player, Gate gate) {
            id = player.qlogin$id();
            java.net.SocketAddress raw = gate.acceptsDirectPeers() && key instanceof PeerSource
                    ? ((PeerSource) key).qlogin$peer() : null;
            session = IdentityResolver.open(gate, id, player.qlogin$name(), player.qlogin$ip(),
                    player.qlogin$online(), raw instanceof java.net.InetSocketAddress
                            ? ((java.net.InetSocketAddress) raw).getAddress() : null);
        }
    }

    public static void tick(Object key, Player player) {
        if (locked(key) && !player.qlogin$detach()) {
            leave(key);
            player.qlogin$kick("QLogin could not leave the vehicle.");
            return;
        }
        if (!READY.isDone()) return;
        Gate gate = READY.getNow(null);
        if (gate == null) {
            player.qlogin$kick("QLogin unavailable. Contact the server owner.");
            return;
        }
        Connection connection = SESSIONS.computeIfAbsent(key, ignored -> new Connection(key, player, gate));
        if (!connection.id.equals(player.qlogin$id())) {
            leave(key);
            return;
        }
        connection.session.tick(player::qlogin$say, player::qlogin$kick, player::qlogin$display);
    }

    public static boolean locked(Object key) {
        Connection connection = key == null ? null : SESSIONS.get(key);
        return connection == null || connection.session.locked();
    }

    static void commandBlocked(Object key) {
        Connection connection = key == null ? null : SESSIONS.get(key);
        if (connection != null) connection.session.commandBlocked();
    }

    public static boolean command(Object key, String line, boolean admin) {
        Connection connection = key == null ? null : SESSIONS.get(key);
        return connection == null || connection.session.command(line, admin);
    }

    /** Only a Netty read timeout on this exact handler may end a session with grace. */
    public static void timedOut(Object key) {
        Connection connection = key == null ? null : SESSIONS.get(key);
        if (connection != null) connection.session.closeAfterTimeout();
    }

    public static java.util.List<String> complete(Object key, String label, String partial, boolean admin) {
        Connection connection = key == null ? null : SESSIONS.get(key);
        if (connection == null || partial.length() > 1024) return java.util.Collections.emptyList();
        return connection.session.complete(label, partial.split(" +", -1), admin);
    }

    public static void leave(Object key) {
        Connection connection = SESSIONS.remove(key);
        if (connection != null) connection.session.close();
    }

    public static int console(String args) {
        Gate gate = READY.getNow(null);
        if (gate == null) {
            LOG.warning("QLogin is not ready");
            return 0;
        }
        try {
            gate.console(args).thenAccept(LOG::info);
            return 1;
        } catch (RejectedExecutionException | IllegalStateException e) {
            LOG.warning("QLogin is busy or stopping");
            return 0;
        }
    }
}
