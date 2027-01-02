# QLogin changes

## 1.2.1 candidate · unreleased

This section describes the tested development branch. The last published baseline for this work is [1.2.0](https://github.com/EpochcraftMC/QLogin/releases/tag/1.2.0). See the [upgrade and rollback guide](docs/upgrade-1.2.1.md), [test scope](docs/verification.md) and [known limits](docs/acceptance.md).

### Security

- [#2](https://github.com/EpochcraftMC/QLogin/issues/2) checks the rider's current connection before a mount and removes a locked rider on join, logout or a restored mount. Paper, Leaf and the four mod loaders were tested with a minecart, boat and horse. A pending second factor keeps the player locked.
- [#3](https://github.com/EpochcraftMC/QLogin/issues/3) rechecks protected Bukkit events and consumed commands after other handlers. Mod hosts enforce their connection checks in packet handlers or legacy Forge events. A separate in-world check verifies the result of a block break on Paper and Leaf.
- [#4](https://github.com/EpochcraftMC/QLogin/issues/4) removes password arguments from administrative resets. Use the console and a separate [private terminal](docs/administration.md#private-password-reset). An accepted reset ends existing sessions and preserves TOTP. Hosts can still record raw player commands before QLogin sees them.

### Migration

- [#5](https://github.com/EpochcraftMC/QLogin/issues/5) requires a clean, single-use preview before applying a batch. Review bounded row references and reasons in the console. The importer checks the source and destination again, saves the database and any matching key, and imports in a transaction.
- [#6](https://github.com/EpochcraftMC/QLogin/issues/6) tracks [13 sources](docs/migration-sources.md). The statuses below apply to native readers. A reviewed three-column CSV is a separate input. MySQL dumps cannot be loaded as SQLite.

| Status | Plugins | Mods |
| --- | --- | --- |
| Partial | AuthMeReloaded 6.1.0 Paper build 2795, offline SQLite with SHA256, BCRYPT or BCRYPT2Y | None |
| Pending verification | LibreLogin, LibreLoginNext, OpeNLogin | AuthCore, EasyAuth, DirectAuth, MixAuth, LoongAuth, SimpleAuth, BeaconAuth |
| Unsupported | HLogin, nLogin | None |

### Optional features and compatibility

- [#7](https://github.com/EpochcraftMC/QLogin/issues/7) stays deferred. Every new connection is checked again. There is no grace-period switch or IP-based login.
- [#8](https://github.com/EpochcraftMC/QLogin/issues/8) adds read-only `qlogin doctor` diagnostics and a configuration version. Unversioned settings and custom languages remain in place. Follow the [private disclosure process](SECURITY.md) for security concerns.
- Restored local console administration on 1.12.2 Fabric and Quilt and player registration on 1.12.2 Forge. The 26.4 and 26.4.1 mod command trees now use the game's serializable arguments. Restored the resource metadata required by Forge from 1.13.2 through 1.16.5.
- [#9](https://github.com/EpochcraftMC/QLogin/issues/9) is a [design proposal](docs/command-design.md). The candidate retains current player commands and aliases.

## 1.2.0

### Player experience

- Registration, sign-in and authenticator prompts use titles and subtitles. A timed action bar shows the remaining seconds and changes color for the last ten seconds.
- Customize English and Simplified Chinese messages, or create a language file with just your overrides.
- Link a verified email address, recover a password and enroll a time-based authenticator.

### Authentication

- Enforce connection-level command restrictions while locked, including operator commands. The first factor alone cannot unlock an account with two-step verification.
- Keep sign-in state scoped to the live connection. Publish login events on the host tick after verification succeeds.
- Queue database and password work away from gameplay. Keep SMTP delivery on a separate bounded worker. Storage errors keep the affected connection locked.
- Store new passwords with PBKDF2-HMAC-SHA256 and a random salt. Upgrade supported old records on verification. Encrypt authenticator keys and email addresses with a local key.
- Track failures for both source IP and player identity across reconnects. Reject reuse of an accepted authenticator time step.

### Server owners and developers

- Manage accounts with `/qlogin`. Preview and apply AuthMe (SHA-256 and BCrypt) or compatible CSV imports from the server console with a destination backup and transactional writes.
- Opt in to verified online-mode Java or Floodgate sign-in. Standalone Geyser recognition does not grant automatic authentication.
- Integrate using `QLoginApi`, `LoginEvent` or the synchronous Bukkit event. All QLogin runtime classes now use the `epochcraft.cn.qlogin` namespace.
- Share one Java authentication core between the four mod loaders and Paper. Keep existing database paths and import old Paper configuration values on first upgrade.

### Upgrade

Back up the entire data directory before installing. Use only the JAR for your host. Read the [1.2.0 configuration guide](https://github.com/EpochcraftMC/QLogin/blob/1.2.0/core/src/main/resources/qlogin/CONFIG.md) for migration formats, security options and recovery instructions. Version 1.2.0 covers Minecraft 1.12.2 through 26.4.1. Older Forge builds remain in the previous release.
