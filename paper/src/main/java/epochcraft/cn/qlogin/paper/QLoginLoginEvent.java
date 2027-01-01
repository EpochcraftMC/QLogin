package epochcraft.cn.qlogin.paper;

import epochcraft.cn.qlogin.api.LoginEvent;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/** Synchronous Bukkit notification after all required factors have succeeded. */
public final class QLoginLoginEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();
    private final LoginEvent login;

    public QLoginLoginEvent(LoginEvent login) { this.login = login; }
    public LoginEvent getLogin() { return login; }
    @Override public HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
