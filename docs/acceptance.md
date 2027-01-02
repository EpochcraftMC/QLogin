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

## Event conflicts (#3)

`AccessGuard` applies the current connection's restrictions at LOWEST and again at HIGHEST. The first pass consumes QLogin commands once and replaces the event text. The final pass also remembers an earlier denial when the command, actor or authentication state changed. At the first scheduled tick the plugin re-registers its final checks after startup plugins at the same priority. No MONITOR listener writes to an event.

Use `qworld <name> conflict` on a flat, private modern Paper or Leaf test world. [ConflictCases](../tests/paper/ConflictCases.java) runs two cases for each of block break/place, inventory click/drag, pickup/drop, item/entity interaction, chat, command, tab completion and vehicle entry. One changes cancellation at HIGHEST between the two QLogin passes. The other starts cancelled. Each event is synthetic and is checked after dispatch. A separate call to the server's `Player.breakBlock` targets one temporary glass block in empty space and checks its actual state, then removes it. The fixture also checks player position and inventory contents. Only install the fixture in its dedicated loopback world.

The modern mod hosts cancel restricted packets at handler entry. Legacy Forge uses LOWEST (late on the Forge bus) for cancellable hooks. These mechanisms cannot undo a different plugin's direct side effects, a later HIGHEST registration, a listener that changes an event at MONITOR or a mod replacing the host implementation. Validate the actual server stack. Never assume a cancelled command is absent from server or proxy logs.

The same four Paper/Leaf hosts above passed all six player states, including 576 synthetic dispatches (12 types × 2 orderings × 6 states × 4 builds) and 24 in-world glass breaks. The 1.21.11 servers had the Geyser stack loaded. After logout the player's foot height may be below the flat world's surface. The test therefore places its temporary block two blocks above foot height. Ordinary players, signed-in operators and operators waiting for TOTP were included. No third-party production plugin suite, native Bedrock login or mod event conflict suite was used.

## Private resets (#4)

Use [the local reset procedure](administration.md#private-password-reset). A disposable Windows pseudo-terminal tested the packaged helper on the Paper JAR, Fabric 1.21.11 and Forge 1.12.2. All three hid both inputs and rejected redirected input. Core tests cover replay, timeout, restart, name/UUID binding, reload, wrong account, malformed files, password changes, account locks, retained TOTP, old aliases and disconnecting multiple sessions. Reset files inherit directory ACLs on Windows. Restrict the directory to the service account.

| Loopback test | Host saw the dummy old-style argument | Later test listener saw it | Reset password during the new reset |
| --- | --- | --- | --- |
| Paper 1.21.11 and 26.4.1, original 1.2.0, default logging | Yes | Yes | N/A |
| Same builds, candidate with default logging | Yes | No | Absent from both host outputs |
| Same builds, candidate with host command logging off | No | No | Absent, including the subsequent player login |
| Fabric, Quilt, Forge, NeoForge on 1.21.11 | No | No listener installed | Absent, including the subsequent player login |

On all four mod servers the signed-in operator's old reset form was refused. The server console started and confirmed the private reset. The old connection was disconnected and the replacement password still led to a TOTP prompt. The two Paper builds also disconnected the previous player. We measured console output and local server logs with generated test values. Proxy logs, production auditing plugins and third-party client history were not tested. Never type a final password in an admin command. Other player commands may be logged by the host before QLogin handles them.

## Offline migration (#5)

The shared core requires a fresh, matching preview. A new preview or any apply attempt invalidates the old one. It stores only the mode, fingerprints, database counters and ten-minute deadline in memory. The same validation runs twice. The console receives bounded row references and counts, with no exported report. Protect console logs under the host's retention policy. See [migration](migration.md) for supported inputs and field limits.

Twelve migration tests cover a standalone SQLite source, CSV, duplicate and conflicting identities, case differences, missing and premium UUIDs, old TOTP, unknown password formats, prohibited fields, oversized lines, changed bytes with identical account contents, source switching, expiry, restart, access control, changed destination, wrong backup key and recovery with encrypted factors. A database trigger aborting the second insert leaves both test accounts absent. Byte comparisons cover the source and destination after preview. The packaged mod probe exercises both old mod database layouts. The packaged Paper probe requires preview before applying to a Paper database.

A separate loopback exercise used the official AuthMe 6.1.0 Paper build 2795 on Paper 1.21.11 build 133 with command-based registration, SQLite and an offline Java test profile. After clean shutdown, a second server previewed and applied a copy using `authme-offline`. The original password worked, the verifier was upgraded on successful sign-in and the input copy's checksum was unchanged. No production database or remote SQL connection was used.

## Reconnect decision (#7)

The 1.2.1 candidate has no reconnect grace, token, cache, implicit IP trust or new switch. Each new connection starts locked. A full sign-in is required according to the current policy. Existing optional online-mode and Floodgate first-factor decisions are evaluated again on each connection. An enrolled second factor still applies. A successful login event or the API's aggregate UUID status cannot authorize a new connection.

[ReconnectTest](../core/src/test/java/epochcraft/cn/qlogin/ReconnectTest.java) checks overlapping and subsequent sessions, same offline name/UUID/IP, a different account behind the same IP, a different or unknown address, restart, logout, password change, staff lock, deletion, pending TOTP, completed TOTP, provider transitions and factor removal. The three tests passed with controlled identities. The vehicle cases above also verify that a real loopback player starts locked after reconnecting.

The adapters currently expose a generic connection close. They cannot reliably distinguish a transport failure from a voluntary exit, a kick or a backend transfer. The host identity assertion and address alone cannot prove continuity through a proxy. A controlled online-mode Java account and an actual linked Bedrock account were unavailable. Enabling a grace period is deferred.

For a future implementation require a fresh verified identity assertion, known trusted ingress and a transport-loss signal. Give only a fully authenticated connection a single-use, short-lived in-memory entitlement. Bind it to the account, host identity source and mapping, connection generation, verified address and current policy. Consume atomically and enforce the current second factor. Invalidate on logout, staff lock/delete/reset, password or factor changes, identity change, timeout and restart. Verify same-account success once, rejection after use or expiry, changed IP, unknown forwarding, simultaneous joins and every revocation path on both verified host types before adding an opt-in setting.
