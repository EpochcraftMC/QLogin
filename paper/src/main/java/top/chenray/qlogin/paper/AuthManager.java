package top.chenray.qlogin.paper;

import org.bukkit.entity.Player;

import java.util.Map;
import java.util.HashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Set;
import java.util.UUID;

public class AuthManager {

    private final QLoginPaper plugin;
    private final Set<UUID> loggedInPlayers = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> pending = new HashMap<>();
    private final Map<UUID, Integer> failures = new HashMap<>();

    public void begin(Player player) {
        UUID id = player.getUniqueId();
        loggedInPlayers.remove(id);
        failures.remove(id);
        pending.put(id, System.nanoTime());
    }

    public void forget(Player player) {
        UUID id = player.getUniqueId();
        loggedInPlayers.remove(id);
        pending.remove(id);
        failures.remove(id);
    }

    public void tick() {
        int timeout = plugin.getConfig().getInt("timeout", 60);
        if (timeout <= 0) return;
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            Long start = pending.get(player.getUniqueId());
            if (start != null && System.nanoTime() - start >= timeout * 1_000_000_000L) {
                player.kickPlayer("登录超时，请重新连接");
            }
        }
    }

    public boolean validLength(String password) {
        return password.length() >= Math.max(1, plugin.getConfig().getInt("min-length", 4))
            && password.length() <= plugin.getConfig().getInt("max-length", 32);
    }

    private void markLoggedIn(Player player) {
        pending.remove(player.getUniqueId());
        failures.remove(player.getUniqueId());
        loggedInPlayers.add(player.getUniqueId());
    }

    public AuthManager(QLoginPaper plugin) {
        this.plugin = plugin;
    }

    /**
     * 注册
     */
    public boolean register(Player player, String password) {
        if (!validLength(password)) return false;
        String uuid = player.getUniqueId().toString();
        if (plugin.getDatabaseManager().isRegistered(uuid)) {
            return false; // 已注册
        }
        String hash = PasswordHasher.createPasswordHash(password);
        boolean success = plugin.getDatabaseManager().registerPlayer(uuid, player.getName(), hash);
        if (success) {
            markLoggedIn(player);
        }
        return success;
    }

    /**
     * 登录
     */
    public boolean login(Player player, String password) {
        String uuid = player.getUniqueId().toString();
        String storedHash = plugin.getDatabaseManager().getPasswordHash(uuid);
        if (storedHash == null) {
            return false; // 未注册
        }
        if (PasswordHasher.verifyPassword(password, storedHash)) {
            markLoggedIn(player);
            plugin.getDatabaseManager().updateLastLogin(uuid, player.getName());
            return true;
        }
        int limit = plugin.getConfig().getInt("max-attempts", 5);
        if (limit > 0 && failures.merge(player.getUniqueId(), 1, Integer::sum) >= limit) {
            player.kickPlayer("登录尝试次数过多，请重新连接");
        }
        return false;
    }

    /**
     * 退出登录
     */
    public void logout(Player player) {
        begin(player);
    }

    /**
     * 是否已登录
     */
    public boolean isLoggedIn(Player player) {
        return loggedInPlayers.contains(player.getUniqueId());
    }

    /**
     * 是否已注册
     */
    public boolean isRegistered(Player player) {
        return plugin.getDatabaseManager().isRegistered(player.getUniqueId().toString());
    }

    /**
     * 修改密码
     */
    public boolean changePassword(Player player, String oldPassword, String newPassword) {
        if (!isLoggedIn(player) || !validLength(newPassword)) return false;
        String uuid = player.getUniqueId().toString();
        String storedHash = plugin.getDatabaseManager().getPasswordHash(uuid);
        if (storedHash == null) return false;
        if (!PasswordHasher.verifyPassword(oldPassword, storedHash)) return false;
        String newHash = PasswordHasher.createPasswordHash(newPassword);
        return plugin.getDatabaseManager().updatePassword(uuid, newHash);
    }
}
