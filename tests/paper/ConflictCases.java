package dev.qlogincheck;

import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.event.server.TabCompleteEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.util.*;

/** Restricted to synthetic events and one temporary block in an isolated loopback test world. */
final class ConflictCases implements Listener {
    private final Plugin plugin;
    private Event synthetic;
    private boolean observed;
    private Player testPlayer;
    private Block testBlock;

    ConflictCases(Plugin plugin) {
        this.plugin = plugin;
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        for (Class<? extends Event> type : Arrays.asList(BlockBreakEvent.class, BlockPlaceEvent.class,
                InventoryClickEvent.class, InventoryDragEvent.class, EntityPickupItemEvent.class,
                PlayerDropItemEvent.class, PlayerInteractEvent.class, PlayerInteractEntityEvent.class,
                AsyncPlayerChatEvent.class, PlayerCommandPreprocessEvent.class, TabCompleteEvent.class,
                VehicleEnterEvent.class)) {
            plugin.getServer().getPluginManager().registerEvent(type, this, EventPriority.HIGHEST,
                    (listener, event) -> {
                        if (event != synthetic) {
                            if (!(event instanceof BlockBreakEvent) || testBlock == null) return;
                            BlockBreakEvent breaking = (BlockBreakEvent) event;
                            if (breaking.getPlayer() != testPlayer || !testBlock.equals(breaking.getBlock())) return;
                        }
                        observed = true;
                        ((Cancellable) event).setCancelled(false);
                        if (event instanceof PlayerInteractEvent) {
                            ((PlayerInteractEvent) event).setUseItemInHand(Event.Result.ALLOW);
                            ((PlayerInteractEvent) event).setUseInteractedBlock(Event.Result.ALLOW);
                        }
                    }, plugin, false);
        }
    }

    /** Only indicates whether a fixed non-secret test marker reached this listener. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void marker(PlayerCommandPreprocessEvent event) {
        if (event.getPlayer().getName().startsWith("QTest") && event.getMessage().endsWith("QLogin_Test_Marker")) {
            plugin.getLogger().info("QCHECK command marker visible");
        }
    }

    private void fire(Event event, boolean expected, boolean conflict) {
        observed = false;
        synthetic = conflict ? event : null;
        Cancellable action = (Cancellable) event;
        if (!conflict) action.setCancelled(true);
        try {
            plugin.getServer().getPluginManager().callEvent(event);
            if (observed != conflict || action.isCancelled() != (expected || !conflict))
                throw new IllegalStateException(event.getEventName() + " cancelled=" + action.isCancelled());
            if (expected && event instanceof PlayerInteractEvent &&
                    (((PlayerInteractEvent) event).useItemInHand() != Event.Result.DENY ||
                     ((PlayerInteractEvent) event).useInteractedBlock() != Event.Result.DENY))
                throw new IllegalStateException("interaction flags");
        } finally {
            synthetic = null;
        }
    }

    // Exercise a real game action as well as the synthetic event matrix. Only the temporary
    // block at this coordinate is in scope, for the duration of the synchronous breakBlock call.
    private void worldBreak(Player p, boolean locked) {
        Block before = p.getLocation().getBlock().getRelative(2, 2, 0);
        if (!before.isEmpty()) throw new IllegalStateException("Fixture needs an empty adjacent block");
        try {
            before.setType(Material.GLASS);
            observed = false;
            testPlayer = p;
            testBlock = before;
            boolean broken = (Boolean) Player.class.getMethod("breakBlock", Block.class).invoke(p, before);
            if (!observed || broken == locked || before.isEmpty() == locked)
                throw new IllegalStateException("Unexpected protected block change");
        } catch (ReflectiveOperationException failed) {
            throw new IllegalStateException("World break fixture requires modern Paper", failed);
        } finally {
            testPlayer = null;
            testBlock = null;
            before.setType(Material.AIR);
        }
    }

    void check(Player p, boolean locked) {
        try {
            Player.class.getMethod("breakBlock", Block.class);
            worldBreak(p, locked);
            plugin.getLogger().info("CHECKED world break");
        } catch (NoSuchMethodException oldApi) {
            plugin.getLogger().info("CHECKED dispatch only");
        }
        Block block = p.getLocation().getBlock().getRelative(BlockFace.DOWN);
        ItemStack sample = new ItemStack(Material.STONE);
        Item item = p.getWorld().dropItem(p.getLocation(), sample);
        Minecart cart = p.getWorld().spawn(p.getLocation(), Minecart.class);
        try {
            for (boolean conflict : new boolean[]{true, false}) {
                fire(new BlockBreakEvent(block, p), locked, conflict);
                fire(new BlockPlaceEvent(block, block.getState(), block, sample, p, true), locked, conflict);
                fire(new InventoryClickEvent(p.getOpenInventory(), InventoryType.SlotType.CONTAINER,
                        9, ClickType.LEFT, InventoryAction.PICKUP_ALL), locked, conflict);
                fire(new InventoryDragEvent(p.getOpenInventory(), sample, sample, false,
                        Collections.singletonMap(9, sample)), locked, conflict);
                fire(new EntityPickupItemEvent(p, item, 0), locked, conflict);
                fire(new PlayerDropItemEvent(p, item), locked, conflict);
                fire(new PlayerInteractEvent(p, Action.RIGHT_CLICK_BLOCK, sample, block, BlockFace.UP), locked, conflict);
                fire(new PlayerInteractEntityEvent(p, cart), locked, conflict);
                fire(new AsyncPlayerChatEvent(false, p, "test", new HashSet<>()), locked, conflict);
                fire(new PlayerCommandPreprocessEvent(p, "/qworld-test"), locked, conflict);
                fire(new TabCompleteEvent(p, "/help", new ArrayList<>(Collections.singleton("test"))), locked, conflict);
                fire(new VehicleEnterEvent(cart, p), locked, conflict);
            }
        } finally {
            cart.remove();
            item.remove();
        }
    }
}
