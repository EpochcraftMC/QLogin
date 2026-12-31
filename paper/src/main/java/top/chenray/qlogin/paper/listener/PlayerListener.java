package top.chenray.qlogin.paper.listener;

import org.bukkit.entity.Player;
import org.bukkit.command.PluginCommand;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import top.chenray.qlogin.paper.QLoginPaper;
import java.util.Locale;
import java.util.Arrays;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.*;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import top.chenray.qlogin.paper.AuthManager;

public class PlayerListener implements Listener {

    private final AuthManager authManager;

    private final QLoginPaper plugin;

    public PlayerListener(QLoginPaper plugin, AuthManager authManager) {
        this.plugin = plugin;
        this.authManager = authManager;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();

        authManager.begin(player);
        if (authManager.isRegistered(player)) {
            player.sendMessage("§e请输入 /login <密码> 登录");
        } else {
            player.sendMessage("§e请使用 /register <密码> <确认密码> 注册");
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerQuit(PlayerQuitEvent event) {
        authManager.forget(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (authManager.isLoggedIn(event.getPlayer()) || event.getTo() == null) return;

        // 防止未登录玩家移动
        if (event.getFrom().getX() != event.getTo().getX() ||
                event.getFrom().getY() != event.getTo().getY() ||
                event.getFrom().getZ() != event.getTo().getZ()) {
            event.setTo(event.getFrom());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBlockBreak(BlockBreakEvent event) {
        if (!authManager.isLoggedIn(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (!authManager.isLoggedIn(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onEntityDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player) {
            Player player = (Player) event.getEntity();
            if (!authManager.isLoggedIn(player)) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player) {
            Player player = (Player) event.getPlayer();
            if (!authManager.isLoggedIn(player)) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInventoryClick(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player) {
            Player player = (Player) event.getWhoClicked();
            if (!authManager.isLoggedIn(player)) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerChat(AsyncPlayerChatEvent event) {
        if (!authManager.isLoggedIn(event.getPlayer())) {
            event.setCancelled(true);
            event.getPlayer().sendMessage("§c请先登录再发言");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerCommand(PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();
        if (authManager.isLoggedIn(player)) return;

        // Own the dispatch while locked, including aliases claimed by another plugin.
        event.setCancelled(true);
        String raw = event.getMessage();
        if (!raw.startsWith("/")) return;
        String[] tokens = raw.substring(1).split(" +");
        String label = tokens.length == 0 ? "" : tokens[0].toLowerCase(Locale.ROOT);
        String canonical = preLoginCommand(label);
        if (canonical == null) {
            player.sendMessage("§c请先登录再使用其他命令");
            return;
        }
        PluginCommand command = plugin.getCommand(canonical);
        if (command != null && command.getPlugin() == plugin) {
            command.execute(player, label, Arrays.copyOfRange(tokens, 1, tokens.length));
        }
    }

    static String preLoginCommand(String label) {
        switch (label) {
            case "login": case "l": case "log": return "login";
            case "register": case "reg": return "register";
            default: return null;
        }
    }

    @EventHandler
    public void onAttack(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player && !authManager.isLoggedIn((Player) event.getDamager())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (!authManager.isLoggedIn(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerDropItem(PlayerDropItemEvent event) {
        if (!authManager.isLoggedIn(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (!authManager.isLoggedIn(event.getPlayer())) {
            event.setCancelled(true);
        }
    }
}
