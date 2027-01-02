# QLogin developer API

[Guides](README.md) · [简体中文](zh-CN/developer.md)

Compile against the QLogin core or the matching server JAR as a provided dependency. The server supplies QLogin at runtime. Do not bundle its classes in your integration. The API is in `epochcraft.cn.qlogin.api`. Both the mod and Paper share the same event data.

## Paper

Declare `depend: [QLoginPaper]` in your plugin descriptor. Resolve the service after QLogin is enabled. Import `epochcraft.cn.qlogin.api.QLoginApi` and use the following snippet in your plugin. A [full plugin class](zh-CN/developer.md#paper-或-spigot) is available in the Chinese guide.

```java
QLoginApi api = getServer().getServicesManager().load(QLoginApi.class);
if (api == null) {
    getLogger().warning("QLogin is unavailable");
    return;
}
AutoCloseable subscription = api.onLogin(event -> {
    getLogger().info("Login method " + event.getMethod());
});
```

Keep the subscription and call `close()` when disabling your integration. Alternatively, register a Bukkit listener for `epochcraft.cn.qlogin.paper.QLoginLoginEvent` with the plugin manager.

```java
@EventHandler
public void signedIn(QLoginLoginEvent event) {
    LoginEvent login = event.getLogin();
    UUID playerId = login.getPlayerId();
    // Run a short server-thread action here.
}
```

Choose one notification mechanism to avoid duplicate processing.

## Fabric, Quilt, Forge and NeoForge

Depend on mod ID `qlogin` on the dedicated server. Use the instance returned by `epochcraft.cn.qlogin.ModGate.api()`.

```java
QLoginApi api = ModGate.api();
AutoCloseable subscription = api.onLogin(event -> {
    UUID playerId = event.getPlayerId();
    boolean twoFactors = event.hasSecondFactor();
});
```

Notifications run on the host tick after all required factors succeed. A fresh sign-in after logout generates a new event. A pending challenge, failed attempt or expired connection never counts as a successful login. Hand off slow work to your own executor. The event cannot grant or revoke authentication. It excludes credentials, network addresses and recovery data.

| Method | Meaning |
| --- | --- |
| `getPlayerId()` | UUID observed by the host |
| `getName()` | Server-provided player name |
| `getMethod()` | First factor, one of `REGISTRATION`, `PASSWORD`, `ONLINE_MODE`, `FLOODGATE` or `RECONNECT` |
| `hasSecondFactor()` | Whether an authenticator code completed this sign-in |

`api.isAuthenticated(uuid)` reports whether an active authenticated connection exists. Never authorize a particular connection by a global UUID lookup.

## Embedding the standalone core

Open one `Gate` per data directory. Provide Gson, BCrypt (including Bytes), Bouncy Castle and SQLite JDBC as declared in [core/build.gradle](../core/build.gradle). Use a fresh `Gate.Session` on every connection. The default `connect(uuid, name, ip)` trusts no external identity. Only a trusted server adapter may call the overload accepting an `Identity`.

Call `session.tick(sendMessage, disconnect, display)` on the host thread. Treat `session.command(raw, isAdmin)` returning true as consumed or blocked. Derive privileges from server state. Gate protected actions with `session.locked()`. Call `session.close()` on disconnect and `gate.close()` on shutdown. Startup failure must leave access locked. Reserve `gate.console(arguments)` for trusted server console input.

## Timeout recovery in 1.2.2

`LoginEvent.Method.RECONNECT` indicates a single completed recovery after a new host identity check. A disconnect, pending challenge or expired recovery produces no success event. Check `hasSecondFactor()` separately. Update exhaustive switches before upgrading. Treat each successful login as a new connection and expire any integration-specific session on quit. No event contains a reusable proof, socket or XUID.
