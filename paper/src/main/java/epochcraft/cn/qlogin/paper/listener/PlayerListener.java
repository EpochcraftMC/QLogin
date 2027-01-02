package epochcraft.cn.qlogin.paper.listener;

import epochcraft.cn.qlogin.paper.QLoginPaper;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.event.player.PlayerQuitEvent;

public final class PlayerListener implements Listener {
    private final QLoginPaper plugin;

    public PlayerListener(QLoginPaper plugin) { this.plugin = plugin; }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void login(PlayerLoginEvent event) {
        if (!plugin.ready()) event.disallow(PlayerLoginEvent.Result.KICK_OTHER, "QLogin unavailable.");
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void join(PlayerJoinEvent event) { plugin.begin(event.getPlayer()); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void quit(PlayerQuitEvent event) { plugin.forget(event.getPlayer()); }
}
