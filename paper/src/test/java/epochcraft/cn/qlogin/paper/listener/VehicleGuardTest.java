package epochcraft.cn.qlogin.paper.listener;

import epochcraft.cn.qlogin.Gate;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Vehicle;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.event.vehicle.VehicleMoveEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.spigotmc.event.entity.EntityMountEvent;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class VehicleGuardTest {
    @TempDir Path folder;
    private final List<Player> disconnected = new ArrayList<>();
    private final Map<Player, Gate.Session> sessions = new IdentityHashMap<>();
    private final java.util.function.Predicate<Player> locked = p -> !sessions.containsKey(p) || sessions.get(p).locked();
    private final VehicleGuard guard = new VehicleGuard(locked, disconnected::add);
    private final AccessGuard access = new AccessGuard(null, locked, (p, raw) -> false);

    static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }

    static class Rider {
        Location location = new Location(null, 1, 2, 3);
        boolean mounted, stuck, denied;
        int exits;
        final Player player = proxy(Player.class, (proxy, method, args) -> {
            switch (method.getName()) {
                case "isInsideVehicle": return mounted;
                case "getLocation":
                    if (args == null) return location.clone();
                    Location dest = (Location) args[0];
                    dest.setX(location.getX());
                    dest.setY(location.getY());
                    dest.setZ(location.getZ());
                    return dest;
                case "leaveVehicle":
                    exits++;
                    if (stuck) return false;
                    mounted = false;
                    location.setX(99);
                    return true;
                case "teleport":
                    if (denied) return false;
                    location = (Location) args[0];
                    return true;
                default: throw new AssertionError("Unexpected player operation " + method.getName());
            }
        });
    }

    private Vehicle vehicle(Entity... passengers) {
        return proxy(Vehicle.class, (obj, method, args) -> {
            if ("getPassengers".equals(method.getName())) return Arrays.asList(passengers);
            if ("isEmpty".equals(method.getName())) return passengers.length == 0;
            throw new AssertionError("Unexpected vehicle operation " + method.getName());
        });
    }

    private void events(Player rider, boolean blocked) {
        Vehicle vehicle = vehicle();
        VehicleEnterEvent entry = new VehicleEnterEvent(vehicle, rider);
        access.check(entry, locked.test(rider), true);
        assertEquals(blocked, entry.isCancelled());
        EntityMountEvent mount = new EntityMountEvent(rider, vehicle);
        access.check(mount, locked.test(rider), true);
        assertEquals(blocked, mount.isCancelled());
        entry.setCancelled(true);
        mount.setCancelled(true);
        access.check(entry, locked.test(rider), true);
        access.check(mount, locked.test(rider), true);
        assertTrue(entry.isCancelled());
        assertTrue(mount.isCancelled());
    }

    @Test void loginLogoutAndSameUuidReconnectUseOnlyThisConnection() throws Exception {
        try (Gate gate = new Gate(folder)) {
            UUID id = UUID.randomUUID();
            Rider first = new Rider(), second = new Rider();
            events(first.player, true);
            Gate.Session auth = gate.connect(id, "Test", "192.0.2.5");
            sessions.put(first.player, auth);
            events(first.player, true);
            auth.command("/reg example-pass example-pass", false);
            gate.console("status").get(30, TimeUnit.SECONDS);
            events(first.player, true);
            auth.tick(s -> {}, s -> fail("unexpected kick"));
            events(first.player, false);
            sessions.put(second.player, gate.connect(id, "Test", "192.0.2.5"));
            events(second.player, true);
            first.mounted = second.mounted = true;
            guard.check(second.player); // Saved passenger on join.
            assertEquals(1, second.exits);
            assertEquals(1, second.location.getX());
            guard.check(first.player);
            assertEquals(0, first.exits);
            guard.check(second.player);
            second.mounted = true;
            second.location.setX(25);
            guard.move(new VehicleMoveEvent(vehicle(first.player, second.player), first.location, second.location));
            assertEquals(1, second.location.getX());
            assertEquals(2, second.exits);
            assertEquals(0, first.exits);
            auth.command("logout", false);
            guard.check(first.player);
            events(first.player, true);
            assertEquals(1, first.exits);
            assertEquals(1, first.location.getX());
            assertTrue(disconnected.isEmpty());
        }
    }

    @Test void deniedExitOrPositionRestoreCannotUnlockTheRider() {
        Rider stuck = new Rider(), denied = new Rider();
        stuck.mounted = stuck.stuck = true;
        denied.mounted = denied.denied = true;
        guard.check(stuck.player);
        guard.check(denied.player);
        assertEquals(2, disconnected.size());
        assertSame(stuck.player, disconnected.get(0));
        assertSame(denied.player, disconnected.get(1));
    }

    @Test void eventDetachesTheLockedRiderEvenWhenTheVehicleHasNoPassengers() {
        Rider rider = new Rider();
        guard.check(rider.player);
        rider.mounted = true;
        rider.location.setZ(7);
        Vehicle empty = vehicle();
        VehicleEnterEvent enter = new VehicleEnterEvent(empty, rider.player);
        access.check(enter, guard.rejectMount(enter.getEntered()), true);
        assertTrue(enter.isCancelled());
        assertFalse(rider.mounted);
        assertEquals(3, rider.location.getZ());
        enter.setCancelled(false);
        access.check(enter, guard.rejectMount(enter.getEntered()), false);
        assertTrue(enter.isCancelled());
        assertEquals(1, rider.exits);
        assertTrue(disconnected.isEmpty());
        assertFalse(guard.rejectMount(empty));

        rider.mounted = true;
        VehicleGuard authenticated = new VehicleGuard(player -> false, disconnected::add);
        assertFalse(authenticated.rejectMount(rider.player));
        assertTrue(rider.mounted);
        assertEquals(1, rider.exits);
    }

    @Test void nonPlayerMountsRemainIndependent() {
        Vehicle cart = vehicle();
        VehicleEnterEvent event = new VehicleEnterEvent(cart, vehicle());
        access.check(event, false, true);
        assertFalse(event.isCancelled());
        guard.move(new VehicleMoveEvent(cart, null, null));
    }
}
