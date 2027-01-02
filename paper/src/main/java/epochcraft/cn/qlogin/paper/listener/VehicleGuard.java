package epochcraft.cn.qlogin.paper.listener;

import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.event.vehicle.VehicleMoveEvent;
import org.bukkit.plugin.Plugin;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Main-thread passenger checks. The host supplies the lock of this exact Player connection. */
public final class VehicleGuard implements Listener {
    private final Predicate<Player> locked;
    private final Consumer<Player> disconnect;
    private final Map<Player, Location> anchors = new IdentityHashMap<>();

    public VehicleGuard(Predicate<Player> locked, Consumer<Player> disconnect) {
        this.locked = locked;
        this.disconnect = disconnect;
    }

    public void register(Plugin plugin) {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        // The event moved from Spigot into Bukkit. Transitional APIs expose both classes.
        boolean registered = false;
        for (String name : new String[]{"org.bukkit.event.entity.EntityMountEvent",
                "org.spigotmc.event.entity.EntityMountEvent"}) {
            try {
                Class<? extends Event> type = Class.forName(name, false, getClass().getClassLoader())
                        .asSubclass(EntityEvent.class);
                if (!Cancellable.class.isAssignableFrom(type)) throw new IllegalStateException(name);
                plugin.getServer().getPluginManager().registerEvent(type, this, EventPriority.HIGHEST,
                        (listener, event) -> {
                            if (type.isInstance(event)) mount((EntityEvent) event);
                        }, plugin, false);
                registered = true;
            } catch (ClassNotFoundException absent) {
                // Only one of the two names is available on most server versions.
            }
        }
        if (!registered) throw new IllegalStateException("Missing cancellable mount event");
    }

    private boolean restricted(Entity entity) {
        return entity instanceof Player && locked.test((Player) entity);
    }

    void mount(EntityEvent event) {
        if (restricted(event.getEntity())) ((Cancellable) event).setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void enter(VehicleEnterEvent event) {
        if (restricted(event.getEntered())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void move(VehicleMoveEvent event) {
        // VehicleMoveEvent cannot be cancelled. Never eject the vehicle's other passengers.
        if (event.getVehicle().isEmpty()) return;
        for (Entity passenger : event.getVehicle().getPassengers()) {
            if (restricted(passenger)) detach((Player) passenger);
        }
    }

    /** Check at join, on lock transitions and before committing any pending login on the host tick. */
    public void check(Player player) {
        if (!locked.test(player)) {
            forget(player);
            return;
        }
        if (player.isInsideVehicle()) {
            detach(player);
        } else {
            // Update after legitimate host teleports, without allocating a new Location each tick.
            Location anchor = anchors.get(player);
            if (anchor == null) anchors.put(player, player.getLocation());
            else player.getLocation(anchor);
        }
    }

    private void detach(Player player) {
        Location origin = anchors.get(player);
        if (origin == null) origin = player.getLocation();
        player.leaveVehicle();
        if (player.isInsideVehicle()) {
            disconnect.accept(player);
            return;
        }
        Location after = player.getLocation();
        if (origin.getWorld() != after.getWorld() || origin.getX() != after.getX()
                || origin.getY() != after.getY() || origin.getZ() != after.getZ()) {
            if (!player.teleport(origin.clone()) || player.isInsideVehicle()) disconnect.accept(player);
        }
    }

    public void forget(Player player) { anchors.remove(player); }
    public void clear() { anchors.clear(); }
}
