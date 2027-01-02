# QLogin 1.2.2

[Previous release 1.2.1](https://github.com/EpochcraftMC/QLogin/releases/tag/1.2.1) · [Configuration](core/src/main/resources/qlogin/CONFIG.md) · [Developer API](docs/api.md) · [Report an issue](https://github.com/EpochcraftMC/QLogin/issues/new/choose)

Server-side sign-in for Fabric, Quilt, Forge, NeoForge and Paper. Players use the standard Minecraft title and action bar. They do not need a client mod.

**Development build.** The [1.2.2 changes](CHANGELOG.md) include a grouped account menu, optional one-time recovery after a verified timeout, additional offline migration formats and stricter command handling. Download the candidate from the successful full [Actions build](https://github.com/EpochcraftMC/QLogin/actions?query=branch%3Aupdate%2Fqlogin-1.2.2) as `QLogin-packages` for the build-only version. This archive has no runtime, upgrade, API or live-server test results. Use the `-all.7z` archive for the full set. A sample run contains only selected targets.

Before upgrading, stop the server and back up the complete QLogin data directory, including the database and its matching key.

## Documentation

[English guides](docs/README.md) · [简体中文教程](docs/zh-CN/README.md) · [中文验收指南](docs/zh-CN/verification.md)

| Start with | What you will find |
| --- | --- |
| [Upgrade from 1.2.1](docs/upgrade-1.2.2.md) · [中文升级指南](docs/zh-CN/upgrade-1.2.2.md) | Rehearse the update and restore the previous JAR, database, key and settings. |
| [Install or upgrade](docs/installation.md) | Pick one server file, back up accounts and verify the first sign-in. |
| [Player guide](docs/players.md) | Register, log in, change a password, link email or add an authenticator. |
| [Administration](docs/administration.md) | Adjust the countdown, translate prompts and manage accounts. |
| [Integrations](docs/integrations.md) | Configure SMTP, Java online mode, Geyser and Floodgate. |
| [Migration](docs/migration.md) | Preview an AuthMe or CSV import, resolve rejected rows and roll back. |
| [Release checks](docs/verification.md) · [Known limits](docs/acceptance.md) | Distinguish real player tests, loader checks, API coverage and untested combinations. |
| [API](docs/api.md) · [Troubleshooting](docs/troubleshooting.md) | Handle login events and diagnose common setup problems. |

## Install

1. Stop the server and back up the complete QLogin data directory, including `qlogin.key` if present.
2. Choose **one** matching file from the [support matrix](docs/support-matrix.csv). Remove the previous server JAR. The full archive is a collection of alternatives.
3. Restart the server, inspect its log and test sign-in with a regular player before reopening access.

| Server | Package | Destination | Data directory |
| --- | --- | --- | --- |
| Fabric, Quilt, Forge, NeoForge | `QLogin-1.2.2-<loader>-<minecraft>.jar` | `mods/` | `config/loginmod/` |
| Paper or Spigot | `QLogin-Paper-1.12.2-26.4.1-1.2.2.jar` | `plugins/` | `plugins/QLoginPaper/` |

QLogin 1.2.2 targets 54 Minecraft versions from 1.12.2 through 26.4.1. Available loader combinations vary by game version. There are 54 Fabric, 54 Quilt, 46 Forge and 25 NeoForge builds, plus one shared Paper plugin. See [verification scope](docs/verification.md) for test coverage and limitations.

## Player guide

The login screen shows a registration, sign-in or two-step prompt and a countdown. An unauthenticated connection stays locked, including for operators. A reconnection always creates a new session.

| Task | Command |
| --- | --- |
| Create an account | `/register <password> <confirm>` |
| Sign in | `/login <password>`, then `/login <code>` if prompted |
| Lock this connection | `/account logout` |
| Change a password | `/account password <old> <new>` |
| Check or manage email and two-step verification | `/account status` or `/account` |
| Request a reset when email is enabled | `/recover`, then `/recover <code> <new> <confirm>` |

Type `/account` after signing in to see available actions. The [command map](docs/command-design.md) lists old spellings, aliases and console-only operations. Use a unique password. Some game clients, proxies and server plugins keep chat or command history. Review logging, forwarding and transport security before using real credentials.

## Server owners

Run `qlogin status` and `qlogin doctor` in the console. Signed-in operators use `/qlogin` with the same subcommands. The [configuration and migration guide](core/src/main/resources/qlogin/CONFIG.md) covers settings, administration, account recovery, AuthMe (SHA-256 and BCrypt), CSV, backups and rollback.

- To [reset a password](docs/administration.md#private-password-reset), start and confirm the request from the console. Enter the new password in a separate private terminal. Never append it to the command. Review host and proxy command logs before testing with real players.
- Review the [migration sources](docs/migration-sources.md) before importing. There are nine restricted SQLite readers including AuthMe and two separate export workflows. HLogin and nLogin remain unsupported. A clean preview is required before each import.
- Set `reconnect_trusted_direct` and `reconnect_grace_minutes` only on a verified direct connection. Read the [requirements](docs/integrations.md#one-time-timeout-recovery) first. Offline UUIDs and a shared IP never suffice. Enrolled TOTP still applies.
- Set `language` to `zh_cn` for Simplified Chinese, or edit a file in `lang/`. Reload with `qlogin reload`.
- Email recovery, Java online-mode auto-login and Floodgate auto-login start disabled. Geyser players can use normal commands. Automatic sign-in never replaces an enrolled authenticator.
- Keep exactly one active account database. QLogin recognizes both legacy mod schemas and the old Paper database. A successful password check upgrades an old hash. The mod and plugin share one implementation.
- For integrations, use the `epochcraft.cn.qlogin.api` package. The [API guide](docs/api.md) includes examples and lifecycle rules.

## Build from source

The default branch contains the generic authentication library. This release branch contains its server adapters and build tools. Game and loader artifacts are pinned in [versions.json](versions.json) and [tools/dependencies.json](tools/dependencies.json). The build uses a JDK 25 installation, Maven, Python 3.10 or newer and curl. Set `JAVA_HOME` to the JDK. Set `QLOGIN_CACHE` to reuse downloaded game and loader files.

```sh
./gradlew :core:build
python tools/build.py 1.21.1 fabric
python tools/test.py dist/QLogin-1.2.2-fabric-1.21.1.jar
python tools/loader_test.py 1.21.1 fabric
mvn -B -f paper/pom.xml clean package
python paper/check.py
```

On Windows use `gradlew.bat`. The server mod is written to `dist/`. The shaded plugin is written to `paper/target/`. To create the complete ZIP, build every entry from `python tools/matrix.py` first, then run `python tools/bundle.py QLogin-1.2.2-all.zip`.

## Source layout

| Path | Purpose |
| --- | --- |
| [core](core) | Java 8 authentication library, SQLite accounts, API, language resources and tests |
| [adapters](adapters) | Mod host and optional Bedrock identity adapters |
| [src/templates](src/templates) | Typed packet mixins and Forge event bindings |
| [paper](paper) | Bukkit listener, login event, plugin descriptors and API checks |
| [tools](tools) | Version matrix, mapping, reproducible mod packaging and verification |
| [tests](tests) | Packaged JAR tests and disposable loader probes |

[MIT license](LICENSE) · [Change history](CHANGELOG.md) · [Private security reports](SECURITY.md) · [Published 1.2.1 verification](https://github.com/EpochcraftMC/QLogin/blob/1.2.1/docs/verification.md)
