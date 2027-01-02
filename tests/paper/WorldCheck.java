package dev.qlogincheck;

import epochcraft.cn.qlogin.paper.QLoginPaper;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Arrays;

/** Test-only fixture for an isolated loopback world. Never bundle in a player-facing JAR. */
public final class WorldCheck extends JavaPlugin {
    private QLoginPaper auth;
    private ConflictCases conflicts;

    @Override public void onEnable() {
        if (!"127.0.0.1".equals(getServer().getIp())) throw new IllegalStateException("Loopback only");
        conflicts = new ConflictCases(this);
        auth = (QLoginPaper) getServer().getPluginManager().getPlugin("QLoginPaper");
    }

    private static void require(boolean result, String step) {
        if (!result) throw new IllegalStateException(step);
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof ConsoleCommandSender) || args.length != 2 || auth == null) return true;
        Player p = getServer().getPlayerExact(args[0]);
        if (p == null || !p.getName().startsWith("QTest")) return true;
        try {
            boolean locked = auth.locked(p);
            String action = args[1];
            if (action.equals("state")) {
                getLogger().info("QCHECK state locked=" + locked + " riding=" + p.isInsideVehicle());
                return true;
            }
            require(!p.isInsideVehicle(), "already mounted");
            Location pos = p.getLocation();
            ItemStack[] inventory = Arrays.stream(p.getInventory().getContents())
                    .map(item -> item == null ? null : item.clone()).toArray(ItemStack[]::new);
            if (action.equals("conflict")) {
                conflicts.check(p, locked);
                require(pos.distanceSquared(p.getLocation()) == 0.0, "position changed");
                require(Arrays.equals(inventory, p.getInventory().getContents()), "inventory changed");
                getLogger().info("QCHECK PASS conflict locked=" + locked);
                return true;
            }
            boolean hold = action.equals("hold");
            Entity ride;
            switch (action) {
                case "hold":
                case "cart": ride = p.getWorld().spawn(pos, Minecart.class); break;
                case "boat":
                    EntityType boat = Arrays.stream(EntityType.values())
                            .filter(type -> type.name().equals("OAK_BOAT") || type.name().equals("BOAT"))
                            .findFirst().orElseThrow(IllegalStateException::new);
                    ride = p.getWorld().spawnEntity(pos, boat);
                    break;
                case "horse": ride = p.getWorld().spawn(pos, Horse.class); break;
                default: return true;
            }
            try {
                ride.setGravity(false);
                boolean added = ride.addPassenger(p);
                require(added == !locked && p.isInsideVehicle() == !locked, "passenger state");
                if (locked) require(pos.distanceSquared(p.getLocation()) == 0.0, "position changed");
                require(Arrays.equals(inventory, p.getInventory().getContents()), "inventory changed");
                getLogger().info("QCHECK PASS " + action + " locked=" + locked + " mounted=" + added);
            } finally {
                if (!hold || locked) {
                    ride.remove();
                    if (!locked) p.teleport(pos);
                }
            }
        } catch (RuntimeException | AssertionError failure) {
            getLogger().severe("QCHECK FAIL " + failure.getClass().getSimpleName() + " " + failure.getMessage());
        }
        return true;
    }
}
