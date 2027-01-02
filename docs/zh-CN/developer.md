# 开发者接入

[教程首页](README.md) · [API 参考](../api.md) · [接口源码](../../core/src/main/java/epochcraft/cn/qlogin/api)

从 1.2.0 起，Java 根包名为 `epochcraft.cn.qlogin`，公开接口位于 `epochcraft.cn.qlogin.api`。编译时引用对应平台的 QLogin 服务端 JAR，运行时由服务器加载。避免把 QLogin 的类再次打包进自己的项目。

## Paper 或 Spigot

在扩展插件的 `plugin.yml` 中声明依赖。

```yaml
depend: [QLoginPaper]
```

在插件启用后通过 Bukkit 服务管理器读取接口，并在插件停用时取消订阅。

```java
import epochcraft.cn.qlogin.api.QLoginApi;
import org.bukkit.plugin.java.JavaPlugin;

public final class Welcome extends JavaPlugin {
    private AutoCloseable subscription;

    @Override public void onEnable() {
        QLoginApi api = getServer().getServicesManager().load(QLoginApi.class);
        if (api == null) {
            getLogger().warning("QLogin is unavailable");
            return;
        }
        subscription = api.onLogin(event ->
            getLogger().info("Sign-in completed via " + event.getMethod()));
    }

    @Override public void onDisable() {
        if (subscription == null) return;
        try {
            subscription.close();
        } catch (Exception e) {
            getLogger().warning("Could not remove the QLogin listener");
        }
    }
}
```

也可以使用 Bukkit 同步事件 `epochcraft.cn.qlogin.paper.QLoginLoginEvent`。通过 `event.getLogin()` 取得通用事件。两种订阅方式选择一种即可，避免同一登录触发两次业务操作。

## Fabric、Quilt、Forge 和 NeoForge

声明服务端依赖 `qlogin`，在初始化阶段获取接口。以下片段放在你的集成方法里，保存返回的订阅对象并在停用集成时调用 `close()`。

```java
epochcraft.cn.qlogin.api.QLoginApi api = epochcraft.cn.qlogin.ModGate.api();
AutoCloseable subscription = api.onLogin(event -> {
    java.util.UUID playerId = event.getPlayerId();
    boolean usedTotp = event.hasSecondFactor();
});
```

## 事件时机

- 所有必要验证成功后，宿主线程才会触发事件。失败、超时或仍在等待二步验证时没有成功事件。
- `getMethod()` 表示注册、密码、正版在线模式、Floodgate 或短时重连对应的第一步验证方式。`hasSecondFactor()` 表示此次是否使用了验证器。
- `isAuthenticated(uuid)` 可查是否有已登录的活动连接。具体连接的权限控制必须依据该连接自己的会话。
- 回调里只做轻量操作。耗时工作交给集成自己的执行器，访问游戏对象时遵守平台线程要求。

## 1.2.2 新事件类型

`LoginEvent.Method.RECONNECT` 表示新连接已通过身份复核并完成一次性重连。仍需用 `hasSecondFactor()` 判断此次是否完成了二步验证。请为枚举分支补上新值。重连待输入动态码、已过期或失败时，不会产生成功事件。玩家离线后清理集成方的连接状态，避免沿用旧连接权限。事件中不提供重连凭据、IP 或 XUID。
