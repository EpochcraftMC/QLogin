package epochcraft.cn.qlogin.paper.listener;

import epochcraft.cn.qlogin.Gate;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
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
import org.bukkit.plugin.EventExecutor;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Enforce twice, before ordinary listeners and after them. Never clear another plugin's denial. */
public final class AccessGuard {
    private final Predicate<Player> locked;
    private final BiPredicate<Player, String> dispatch;
    private final BiFunction<Player, String, List<String>> complete;
    private final List<Consumer<Listener>> late = new ArrayList<>();
    private final Set<Event> denied = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private final Listener early = new Listener() {};
    private final Plugin plugin;

    public AccessGuard(Plugin plugin, Predicate<Player> locked, BiPredicate<Player, String> dispatch) {
        this(plugin, locked, dispatch, (player, buffer) -> Collections.emptyList());
    }

    public AccessGuard(Plugin plugin, Predicate<Player> locked, BiPredicate<Player, String> dispatch,
                       BiFunction<Player, String, List<String>> complete) {
        this.complete = complete;
        this.plugin = plugin;
        this.locked = locked;
        this.dispatch = dispatch;
    }

    private boolean restricted(Object who) {
        return who instanceof Player && locked.test((Player) who);
    }

    public void register(VehicleGuard vehicles) {
        protect(BlockBreakEvent.class, e -> restricted(e.getPlayer()));
        protect(BlockPlaceEvent.class, e -> restricted(e.getPlayer()));
        protect(EntityDamageEvent.class, e -> restricted(e.getEntity()) ||
                (e instanceof EntityDamageByEntityEvent && restricted(((EntityDamageByEntityEvent) e).getDamager())));
        protect(InventoryOpenEvent.class, e -> restricted(e.getPlayer()));
        protect(InventoryClickEvent.class, e -> restricted(e.getWhoClicked()));
        protect(InventoryDragEvent.class, e -> restricted(e.getWhoClicked()));
        protect(PlayerDropItemEvent.class, e -> restricted(e.getPlayer()));
        protect(EntityPickupItemEvent.class, e -> restricted(e.getEntity()));
        protect(PlayerSwapHandItemsEvent.class, e -> restricted(e.getPlayer()));
        protect(PlayerInteractEvent.class, e -> restricted(e.getPlayer()));
        protect(PlayerInteractEntityEvent.class, e -> restricted(e.getPlayer()));
        protect(PlayerInteractAtEntityEvent.class, e -> restricted(e.getPlayer()));
        protect(PlayerItemConsumeEvent.class, e -> restricted(e.getPlayer()));
        protect(PlayerEditBookEvent.class, e -> restricted(e.getPlayer()));
        protect(AsyncPlayerChatEvent.class, e -> restricted(e.getPlayer()));
        protect(TabCompleteEvent.class, e -> restricted(e.getSender()));
        protect(PlayerMoveEvent.class, e -> !(e instanceof PlayerTeleportEvent) && restricted(e.getPlayer())
                && e.getTo() != null && (e.getFrom().getX() != e.getTo().getX()
                || e.getFrom().getY() != e.getTo().getY() || e.getFrom().getZ() != e.getTo().getZ()));
        protect(PlayerCommandPreprocessEvent.class, e -> restricted(e.getPlayer()));
        optionalChat("io.papermc.paper.event.player.AsyncChatEvent");
        optionalChat("io.papermc.paper.event.player.ChatEvent");
        optionalTab();
        vehicles.register(plugin, this);

        Listener initial = attachFinalChecks();
        // Install after startup listeners at the same priority, without a gap for asynchronous events.
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            attachFinalChecks();
            HandlerList.unregisterAll(initial);
        });
    }

    private Listener attachFinalChecks() {
        Listener owner = new Listener() {};
        for (Consumer<Listener> registration : late) registration.accept(owner);
        return owner;
    }

    private void optionalChat(String name) {
        try {
            Class<? extends PlayerEvent> type = Class.forName(name, false, getClass().getClassLoader())
                    .asSubclass(PlayerEvent.class);
            protect(type, e -> restricted(e.getPlayer()));
        } catch (ClassNotFoundException absent) {
            // Spigot only exposes AsyncPlayerChatEvent.
        }
    }

    private void optionalTab() {
        try {
            Class<? extends Event> type = Class.forName("com.destroystokyo.paper.event.server.AsyncTabCompleteEvent",
                    false, getClass().getClassLoader()).asSubclass(Event.class);
            Method sender = type.getMethod("getSender");
            Method clear = type.getMethod("setCompletions", List.class);
            Method buffer = type.getMethod("getBuffer");
            protect(type, e -> {
                try {
                    Object actor = sender.invoke(e);
                    boolean deny = restricted(actor);
                    // Avoid calling Bukkit permission APIs off-thread. Use the synchronous completer.
                    if (deny || (actor instanceof Player && Gate.ownsInput((String) buffer.invoke(e))))
                        clear.invoke(e, Collections.emptyList());
                    return deny;
                }
                catch (ReflectiveOperationException error) { return true; }
            });
        } catch (ClassNotFoundException absent) {
            // Synchronous completion is still protected.
        } catch (NoSuchMethodException incompatible) {
            throw new IllegalStateException("Unsupported asynchronous completion event", incompatible);
        }
    }

    <E extends Event> void protect(Class<E> type, Predicate<E> deny) {
        if (!Cancellable.class.isAssignableFrom(type)) throw new IllegalArgumentException(type.getName());
        EventExecutor first = (listener, event) -> {
            if (type.isInstance(event)) check(event, deny.test(type.cast(event)), true);
        };
        EventExecutor last = (listener, event) -> {
            if (type.isInstance(event)) check(event, deny.test(type.cast(event)), false);
        };
        plugin.getServer().getPluginManager().registerEvent(type, early, EventPriority.LOWEST, first, plugin, false);
        late.add(owner -> plugin.getServer().getPluginManager().registerEvent(
                type, owner, EventPriority.HIGHEST, last, plugin, false));
    }

    void check(Event event, boolean blocked, boolean first) {
        Cancellable action = (Cancellable) event;
        if (!first && denied.remove(event)) blocked = true;
        if (event instanceof PlayerCommandPreprocessEvent) {
            PlayerCommandPreprocessEvent command = (PlayerCommandPreprocessEvent) event;
            if (first) {
                String raw = command.getMessage();
                if (!action.isCancelled()) {
                    if (dispatch.test(command.getPlayer(), raw)) blocked = true;
                } else if (Gate.ownsInput(raw)) blocked = true;
            } else if (Gate.ownsInput(command.getMessage())) {
                // A later plugin may have rewritten an unrelated command. Never dispatch it here.
                blocked = true;
            }
            if (blocked) command.setMessage("/qlogin:blocked");
        }
        if (!first && !blocked && event instanceof TabCompleteEvent) {
            TabCompleteEvent tab = (TabCompleteEvent) event;
            if (tab.getSender() instanceof Player && Gate.ownsInput(tab.getBuffer())) {
                List<String> safe = new ArrayList<>(tab.getCompletions());
                safe.retainAll(complete.apply((Player) tab.getSender(), tab.getBuffer()));
                tab.setCompletions(safe);
            }
        }
        if (!blocked) return;
        if (first) denied.add(event);
        action.setCancelled(true);
        if (event instanceof TabCompleteEvent) ((TabCompleteEvent) event).setCompletions(Collections.emptyList());
        if (event instanceof PlayerInteractEvent) {
            PlayerInteractEvent interaction = (PlayerInteractEvent) event;
            interaction.setUseInteractedBlock(Event.Result.DENY);
            interaction.setUseItemInHand(Event.Result.DENY);
        }
    }
}
