package epochcraft.cn.qlogin.api;

/** A server-side title, subtitle and action bar. An empty field clears that line. */
@FunctionalInterface
public interface LoginDisplay {
    void show(String title, String subtitle, String actionBar);
}
