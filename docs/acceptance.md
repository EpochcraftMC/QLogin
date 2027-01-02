# Development checks for issues #2–#9

[Plan #10](https://github.com/EpochcraftMC/QLogin/issues/10) · [1.2.0 baseline](verification.md) · [Private reporting](../SECURITY.md)

These checks describe a development branch. The release matrix, release notes and downloads still refer to the published 1.2.0.

## Baseline and decision rules (#8)

Start from tag `1.2.0` at `3a2fe6945fda7e31913cde5dfbdde9078152a2b0`. A local rerun on Windows with Temurin 25.0.4 passed 34 core tests, the shaded Paper smoke check and 53 Spigot API checks (75 members each). Spigot 1.16 has no separate API file.

1. Exercise the current connection with a new player, a known player, an operator, a pending second factor, a complete login, logout and reconnect. Check the world state as well as the event result. Keep a separate record for each server fork, client and identity provider.
2. Check command aliases, log redaction, original configuration, language files and disposable migration sources. Test with the server stopped for backups. Restore the database, sidecars, matching key, configuration and original JAR together. Never test against a production account directory.
3. Rebuild all targets. Separate live world checks from JVM, loader, signature and API checks. Record untested combinations. Hash the tested files before staging. Reject missing, changed or additional artifacts.
4. Record independent results and limits for each issue. Only merged, verified changes belong in a released changelog. A successful build does not authorize publication.

## Vehicle protection (#2)

The Paper adapter checks the connection on vehicle entry, on general entity mounts, on vehicle movement, on join and logout, and before the next login commit. A locked rider is removed individually. If the server cannot detach the rider or restore the locked position, the connection is closed. The guard does not change inventory or move other riders.

The loopback fixture in [tests/paper](../tests/paper/WorldCheck.java) uses a real player whose disposable name starts with `QTest`. Compile it against the Spigot 1.12.2 API and the candidate plugin, with the fixture's own plugin.yml. Install only in a temporary test world bound to 127.0.0.1. Check `qworld <name> state`, then use `cart`, `boat`, `horse` in place of `state` to attempt a plugin mount. Use `hold` after sign-in for logout and disconnect tests. The fixture compares inventory contents and the locked position immediately after each attempt. The state command checks the actual passenger flag again on the next step.

| Java client scenario | Entry and position | Follow-up |
| --- | --- | --- |
| Password pending | All three rejected, position unchanged | No passenger |
| Password accepted, no second factor | All three accepted | Normal riding |
| Logout from minecart | Dismounted, further attempts rejected | No passenger |
| Disconnect while riding, rejoin | Further attempts rejected, position stable during attempts | No inherited login |
| Operator after password, TOTP pending | All three rejected, position unchanged | No passenger |
| Operator after TOTP | All three accepted | Normal riding |

Initial checks used Paper 1.21.11 build 133 and Leaf 1.21.11 build 188 on Java 25, each with and without ViaVersion 5.13.2, Geyser-Spigot 2.13.0 build 1361 and Floodgate 2.2.5 build 143. All six rows passed on each stack. A local Java client was used even with the bridge loaded. Actual Bedrock sign-in and production proxy forwarding remain unverified. The unit tests additionally cover a separate connection with the same UUID, a shared vehicle, an already cancelled event, a failed dismount and a denied position restore.

Paper 26.4.1 build 103 and Leaf 26.3 build 52 passed the same six rows via ViaVersion and ViaBackwards 5.13.2 with a 1.21.11 Java client. This checks translated Java connections on those servers.

### Mod hosts

The generated `Riding` mixin guards the server-side forced mount method. The connection mixin also blocks steering and paddling packets and checks for restored mounts before committing a login. Forge through 1.16.5 uses `EntityMountEvent` plus the per-tick passenger check. A failed detach blocks login and closes the connection. Do not equate packet interception with protection against a mod directly changing world data.

The six scenarios above also passed on Minecraft 1.21.11 Fabric, Quilt, Forge 61.2.7 and NeoForge 21.11.48 (Java 21). The server console summoned each of the three entities, attempted to mount the disposable client with `ride`, and checked actual passenger state using `execute as <player> on vehicle`. Mod tests checked passenger state. Inventory snapshots were checked on the plugin hosts only. The 1.12.2–1.16.5 Forge path has separate API checks and needs its own live-world pass.
