package epochcraft.cn.qlogin.paper;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import epochcraft.cn.qlogin.Gate;
import epochcraft.cn.qlogin.IdentityResolver;
import epochcraft.cn.qlogin.api.QLoginApi;
import epochcraft.cn.qlogin.paper.listener.AccessGuard;
import epochcraft.cn.qlogin.paper.listener.PlayerListener;
import epochcraft.cn.qlogin.paper.listener.VehicleGuard;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.lang.ref.WeakReference;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.RejectedExecutionException;
import java.util.logging.Level;

/** One Paper adapter for all supported APIs. Server login and chat entry points fail closed. */
public final class QLoginPaper extends JavaPlugin {
    private static final String UNAVAILABLE = "QLogin unavailable. Contact the server owner.";
    private final Map<Player, Gate.Session> sessions = Collections.synchronizedMap(new IdentityHashMap<>());
    private final Map<Player, InetAddress> ingress = new IdentityHashMap<>();
    private final VehicleGuard vehicles = new VehicleGuard(this::locked, player -> {
        forget(player);
        player.kickPlayer(UNAVAILABLE);
    });
    private volatile Gate gate;

    @Override public void onEnable() {
        getServer().getPluginManager().registerEvents(new PlayerListener(this), this);
        try {
            new AccessGuard(this, this::locked, this::dispatch, this::completeLine).register(vehicles);
            for (String label : new String[]{"login","l","log","register","reg","logout","changepassword",
                    "changepw","cpw","account","recover","qlogin","loginmod"}) {
                org.bukkit.command.PluginCommand command = getServer().getPluginCommand(label);
                if (command != null && command.getPlugin() != this)
                    getLogger().warning("Another plugin also owns /" + label + ". Check the command configuration.");
            }
            Path directory = getDataFolder().toPath();
            migrateConfig(directory);
            gate = new Gate(directory);
            getServer().getServicesManager().register(QLoginApi.class, gate, this, ServicePriority.Normal);
            gate.onLogin(event -> getServer().getPluginManager().callEvent(new QLoginLoginEvent(event)));
            for (Player player : getServer().getOnlinePlayers()) begin(player);
            getServer().getScheduler().runTaskTimer(this, this::tick, 1L, 1L);
            try { new org.bstats.bukkit.Metrics(this, 36386); }
            catch (RuntimeException | LinkageError e) { getLogger().warning("Optional bStats metrics unavailable"); }
            getLogger().info("QLogin " + getDescription().getVersion() + " ready");
        } catch (Exception | LinkageError failure) {
            getLogger().log(Level.SEVERE, "QLogin initialization failed. Connections are locked until restart.", failure);
            closeService();
            for (Player player : getServer().getOnlinePlayers()) player.kickPlayer(UNAVAILABLE);
        }
    }

    private void migrateConfig(Path directory) throws IOException {
        Path file = directory.resolve("loginmod.json");
        if (Files.exists(file) || !Files.exists(directory.resolve("config.yml"))) return;
        FileConfiguration legacy = getConfig();
        JsonObject data = new JsonObject();
        data.addProperty("language", "zh_cn");
        data.addProperty("login_timeout_seconds", legacy.getInt("timeout", 60));
        data.addProperty("max_login_attempts", legacy.getInt("max-attempts", 5));
        data.addProperty("password_min_length", legacy.getInt("min-length", 4));
        data.addProperty("password_max_length", legacy.getInt("max-length", 32));
        Files.write(file, new GsonBuilder().setPrettyPrinting().create().toJson(data).getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.CREATE_NEW);
        getLogger().info("Copied legacy config.yml settings to loginmod.json. Use loginmod.json for future changes.");
    }

    public boolean ready() { return gate != null; }

    /** Keep the login socket only until this exact Player instance joins. */
    public void ingress(Player player, InetAddress raw, InetAddress presented) {
        if (raw == null || !raw.equals(presented)) return;
        ingress.put(player, raw);
        WeakReference<Player> pending = new WeakReference<>(player);
        getServer().getScheduler().runTaskLater(this, () -> ingress.remove(pending.get()), 1200L);
    }

    public void begin(Player player) {
        forget(player);
        Gate service = gate;
        if (service == null) {
            player.kickPlayer(UNAVAILABLE);
            return;
        }
        InetSocketAddress address = player.getAddress();
        String ip = address == null || address.getAddress() == null ? "unknown" : address.getAddress().getHostAddress();
        Gate.Session session = IdentityResolver.open(service, player.getUniqueId(), player.getName(), ip,
                getServer().getOnlineMode(), ingress.remove(player));
        sessions.put(player, session);
        vehicles.check(player);
    }

    public void forget(Player player) { quit(player, false); }

    public void quit(Player player, boolean timeout) {
        vehicles.forget(player);
        Gate.Session session = sessions.remove(player);
        if (session == null) return;
        if (timeout) session.closeAfterTimeout();
        else session.close();
    }

    private void tick() {
        for (Player player : getServer().getOnlinePlayers()) {
            Gate.Session session = sessions.get(player);
            if (session == null) continue;
            if (session.locked()) vehicles.check(player);
            session.tick(player::sendMessage, player::kickPlayer, (title, subtitle, bar) -> {
                player.sendTitle(title, subtitle, 0, 30, 5);
                player.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacyText(bar));
            });
            if (!session.locked()) vehicles.forget(player);
        }
    }

    public boolean locked(Player player) {
        Gate.Session session = sessions.get(player);
        return session == null || session.locked();
    }

    public boolean dispatch(Player player, String raw) {
        Gate.Session session = sessions.get(player);
        if (session == null) return true;
        boolean wasLocked = session.locked();
        boolean consumed = session.command(raw, player.hasPermission("qlogin.admin"));
        if (!wasLocked && session.locked()) vehicles.check(player);
        return consumed;
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String name = command.getName();
        String line = String.join(" ", args);
        if (sender instanceof Player) {
            dispatch((Player) sender, name + (line.isEmpty() ? "" : " " + line));
        } else if (sender instanceof ConsoleCommandSender && name.equals("qlogin") && ready()) {
            try {
                gate.console(line).thenAccept(reply -> {
                    if (isEnabled()) getServer().getScheduler().runTask(this, () -> sender.sendMessage(reply));
                });
            } catch (RejectedExecutionException | IllegalStateException failure) {
                sender.sendMessage(UNAVAILABLE);
            }
        } else sender.sendMessage("Use /qlogin from the server console.");
        return true;
    }

    @Override public java.util.List<String> onTabComplete(CommandSender sender, Command cmd,
                                                         String alias, String[] args) {
        if (sender instanceof Player) return complete((Player) sender, cmd.getName(), args);
        if (sender instanceof ConsoleCommandSender && cmd.getName().equals("qlogin"))
            return Gate.consoleCompletions(args);
        return Collections.emptyList();
    }

    private java.util.List<String> completeLine(Player player, String buffer) {
        String line = buffer.startsWith("/") ? buffer.substring(1) : buffer;
        int space = line.indexOf(' ');
        return space < 0 ? Collections.emptyList() :
                complete(player, line.substring(0, space), line.substring(space + 1).split(" +", -1));
    }

    private java.util.List<String> complete(Player player, String root, String[] args) {
        Gate.Session session = sessions.get(player);
        return session == null ? Collections.emptyList() :
                session.complete(root, args, player.hasPermission("qlogin.admin"));
    }

    private void closeService() {
        Gate service = gate;
        gate = null;
        sessions.clear();
        ingress.clear();
        vehicles.clear();
        getServer().getServicesManager().unregisterAll(this);
        if (service != null) {
            try { service.close(); }
            catch (Exception e) { getLogger().log(Level.WARNING, "Could not close QLogin", e); }
        }
    }

    @Override public void onDisable() { closeService(); }
}
