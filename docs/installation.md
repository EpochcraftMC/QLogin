# Install or upgrade QLogin

[Guides](README.md) · [Player commands](players.md) · [中文](zh-CN/README.md)

Choose the `QLogin-packages` artifact of a full build-only 1.2.2 [Actions run](https://github.com/EpochcraftMC/QLogin/actions?query=branch%3Aupdate%2Fqlogin-1.2.2). Match the run and file digest in the [matrix](support-matrix.csv). For a server on 1.2.1 follow the [upgrade and restore guide](upgrade-1.2.2.md). Previous installers are on [GitHub Releases](https://github.com/EpochcraftMC/QLogin/releases).

## Choose one server file

Check the server startup log for the **Minecraft version**, **loader** and **Java version**. A game version alone is insufficient to identify a mod. The [support matrix](support-matrix.csv) lists available combinations. Use the Java runtime required by your server distribution.

| Example server | 1.2.2 file | Destination |
| --- | --- | --- |
| Fabric 1.21.1 | `QLogin-1.2.2-fabric-1.21.1.jar` | `mods/` |
| Quilt 1.21.1 | `QLogin-1.2.2-quilt-1.21.1.jar` | `mods/` |
| Forge 1.21.1 | `QLogin-1.2.2-forge-1.21.1.jar` | `mods/` |
| NeoForge 1.21.1 | `QLogin-1.2.2-neoforge-1.21.1.jar` | `mods/` |
| Paper or Spigot | `QLogin-Paper-1.12.2-26.4.1-1.2.2.jar` | `plugins/` |

For older Fabric and Quilt targets, check the mapping column for **Legacy Fabric Intermediary** or **Ornithe Calamus**. Configure a compatible launcher before installing the mod. The shared Paper file targets the Bukkit API. There is no separate API check for Minecraft 1.16.

## New server

1. Stop the server. Select the matching JAR from the release. If you downloaded an archive, extract just your JAR.
2. Compare its SHA-256 with the release matrix. For example, run one of these commands in the download directory.

   Windows PowerShell

   ```powershell
   Get-FileHash -Algorithm SHA256 .\QLogin-1.2.2-fabric-1.21.1.jar
   ```

   Linux

   ```sh
   sha256sum QLogin-1.2.2-fabric-1.21.1.jar
   ```

3. Copy the file to the destination above. Keep one authentication provider active on the test server.
4. Start the server and run `qlogin status` and `qlogin doctor` in the console. On a mod server the first request can start the service. If it reports that startup is in progress, retry after initialization.
5. Confirm the [data directory](administration.md) contains `loginmod.json`, `lang/` and the account database. Run the [first sign-in check](README.md#first-sign-in) before allowing public connections.

## Upgrade from QLogin 1.1

1. Stop the server. Copy the previous JAR and **entire** data directory to a private backup outside the live server. Include SQLite sidecar files and `qlogin.key` if present.
2. Preserve the existing account database and its filename. QLogin handles `players.db`, `loginmod.db` or Paper's `qlogin.db`. Keep exactly one active database in the directory.
3. Remove the old JAR and install the new one. On Paper, existing `config.yml` timeout, retry and password length settings are copied on the first startup if `loginmod.json` is absent.
4. Compare the active settings with `loginmod.defaults-1.2.2.json`. Add desired options to `loginmod.json`. Existing translations stay in place. New missing entries use bundled text.
5. Test an existing account and a new registration. A successful password check can update the stored format. Confirm both accounts still work after a restart.

## Roll back

Stop the server and preserve a separate copy of the current data. Restore the previous JAR **and its matching complete backup**. Restart with restricted access and verify an existing account. Registrations and changes made after the backup need separate reconciliation. Keep the newer database private until this is complete.

For a move from a different provider, follow [the migration guide](migration.md).
