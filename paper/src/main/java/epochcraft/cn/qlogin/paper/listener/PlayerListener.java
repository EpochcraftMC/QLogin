package epochcraft.cn.qlogin.paper.listener;

import epochcraft.cn.qlogin.paper.QLoginPaper;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.*;
import org.bukkit.event.server.TabCompleteEvent;

public final class PlayerListener implements Listener {
    private final QLoginPaper plugin;

    public PlayerListener(QLoginPaper plugin) { this.plugin = plugin; }

    private boolean locked(Object player) {
        return player instanceof Player && plugin.locked((Player) player);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void login(PlayerLoginEvent event) {
        if (!plugin.ready()) event.disallow(PlayerLoginEvent.Result.KICK_OTHER, "QLogin unavailable.");
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void join(PlayerJoinEvent event) { plugin.begin(event.getPlayer()); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void quit(PlayerQuitEvent event) { plugin.forget(event.getPlayer()); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void move(PlayerMoveEvent event) {
        if (!locked(event.getPlayer()) || event.getTo() == null) return;
        if (event.getFrom().getX() != event.getTo().getX() || event.getFrom().getY() != event.getTo().getY() ||
                event.getFrom().getZ() != event.getTo().getZ()) event.setTo(event.getFrom());
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void command(PlayerCommandPreprocessEvent event) {
        // Consume credentials here even when another plugin has claimed the same alias.
        if (plugin.dispatch(event.getPlayer(), event.getMessage())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void preventRedispatch(PlayerCommandPreprocessEvent event) {
        if (locked(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void chat(AsyncPlayerChatEvent event) {
        if (locked(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void tab(TabCompleteEvent event) {
        if (locked(event.getSender())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void breakBlock(BlockBreakEvent e) { if (locked(e.getPlayer())) e.setCancelled(true); }
    @EventHandler(priority = EventPriority.LOWEST)
    public void placeBlock(BlockPlaceEvent e) { if (locked(e.getPlayer())) e.setCancelled(true); }
    @EventHandler(priority = EventPriority.LOWEST)
    public void damage(EntityDamageEvent e) { if (locked(e.getEntity())) e.setCancelled(true); }
    @EventHandler(priority = EventPriority.LOWEST)
    public void attack(EntityDamageByEntityEvent e) { if (locked(e.getDamager())) e.setCancelled(true); }
    @EventHandler(priority = EventPriority.LOWEST)
    public void open(InventoryOpenEvent e) { if (locked(e.getPlayer())) e.setCancelled(true); }
    @EventHandler(priority = EventPriority.LOWEST)
    public void click(InventoryClickEvent e) { if (locked(e.getWhoClicked())) e.setCancelled(true); }
    @EventHandler(priority = EventPriority.LOWEST)
    public void drag(InventoryDragEvent e) { if (locked(e.getWhoClicked())) e.setCancelled(true); }
    @EventHandler(priority = EventPriority.LOWEST)
    public void drop(PlayerDropItemEvent e) { if (locked(e.getPlayer())) e.setCancelled(true); }
    @EventHandler(priority = EventPriority.LOWEST)
    public void pickup(EntityPickupItemEvent e) { if (locked(e.getEntity())) e.setCancelled(true); }
    @EventHandler(priority = EventPriority.LOWEST)
    public void swap(PlayerSwapHandItemsEvent e) { if (locked(e.getPlayer())) e.setCancelled(true); }
    @EventHandler(priority = EventPriority.LOWEST)
    public void interact(PlayerInteractEvent e) { if (locked(e.getPlayer())) e.setCancelled(true); }
    @EventHandler(priority = EventPriority.LOWEST)
    public void interactEntity(PlayerInteractEntityEvent e) { if (locked(e.getPlayer())) e.setCancelled(true); }
    @EventHandler(priority = EventPriority.LOWEST)
    public void interactAtEntity(PlayerInteractAtEntityEvent e) { if (locked(e.getPlayer())) e.setCancelled(true); }
    @EventHandler(priority = EventPriority.LOWEST)
    public void consume(PlayerItemConsumeEvent e) { if (locked(e.getPlayer())) e.setCancelled(true); }
    @EventHandler(priority = EventPriority.LOWEST)
    public void editBook(PlayerEditBookEvent e) { if (locked(e.getPlayer())) e.setCancelled(true); }
}
