# QLogin

[![Core CI](https://github.com/EpochcraftMC/QLogin/actions/workflows/build.yml/badge.svg?branch=main)](https://github.com/EpochcraftMC/QLogin/actions/workflows/build.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)

QLogin provides server-side registration, sign-in and account recovery for Minecraft. Players can use a standard client.

**[Download server JARs](https://github.com/EpochcraftMC/QLogin/releases/latest)** · [Configuration and migration](core/src/main/resources/qlogin/CONFIG.md) · [Report a bug](https://github.com/EpochcraftMC/QLogin/issues/new?template=bug_report.yml) · [Request a feature](https://github.com/EpochcraftMC/QLogin/issues/new?template=feature_request.yml)

## Documentation

[English guides](docs/README.md) · [简体中文教程](docs/zh-CN/README.md)

| Start with | What you will find |
| --- | --- |
| [Install or upgrade](docs/installation.md) | Pick one server file, back up accounts and verify the first sign-in. |
| [Player guide](docs/players.md) | Register, log in, change a password, link email or add an authenticator. |
| [Administration](docs/administration.md) | Adjust the countdown, translate prompts and manage accounts. |
| [Integrations](docs/integrations.md) | Configure SMTP, Java online mode, Geyser and Floodgate. |
| [Migration](docs/migration.md) | Preview an AuthMe or CSV import, resolve rejected rows and roll back. |
| [API](docs/api.md) · [Troubleshooting](docs/troubleshooting.md) | Handle login events and diagnose common setup problems. |

## Install on a server

Choose **one JAR** for your Minecraft version and server from [Releases](https://github.com/EpochcraftMC/QLogin/releases). Stop the server, back up the entire QLogin data directory including `qlogin.key` if present, and remove the previous JAR. Restart and check sign-in with a regular player before opening access.

| Server | Install location | Data directory |
| --- | --- | --- |
| Fabric, Quilt, Forge, NeoForge | Matching mod in `mods/` | `config/loginmod/` |
| Paper or Spigot | Shared plugin in `plugins/` | `plugins/QLoginPaper/` |

The [1.2.0 server source](https://github.com/EpochcraftMC/QLogin/tree/update/qlogin-1.2.0) includes the loader adapters, [supported combinations](https://github.com/EpochcraftMC/QLogin/blob/update/qlogin-1.2.0/docs/support-matrix.csv) and [verification scope](https://github.com/EpochcraftMC/QLogin/blob/update/qlogin-1.2.0/docs/verification.md). The default branch contains just the shared authentication library, its tests and project files.

## Authentication in 1.2.0

- Titles and an action bar guide registration, sign-in and two-step verification. Set `language` to `zh_cn` for Simplified Chinese or customize the JSON files in `lang/`.
- Use `/account` to manage an authenticator or verified email address. Email recovery requires a configured TLS mail service.
- Use `qlogin status` in the console. The [operator guide](core/src/main/resources/qlogin/CONFIG.md) covers settings, commands, backups, AuthMe (SHA-256 and BCrypt) and CSV import.
- Automatic sign-in for verified Java or Floodgate identities starts disabled. Geyser detection alone never grants access. Enrolled authenticators remain required.
- Existing `players.db`, `loginmod.db` and Paper `qlogin.db` installations are supported. Keep one active database. Back up the key and database together and keep them private.

## Build the core

Use JDK 17 or newer to run Gradle. The library targets Java 8 and has no Minecraft or loader dependency.

```sh
./gradlew :core:build
```

On Windows use `.\gradlew.bat :core:build`. The library and source JARs appear in `core/build/libs/`. Embed the dependencies in [core/build.gradle](core/build.gradle) with the library. SQLite JDBC loads a native library. Follow your host's native access policy on JDK 24 and later.

## Integrate the library

The Java package is `epochcraft.cn.qlogin`. Update imports when upgrading. The [public API](core/src/main/java/epochcraft/cn/qlogin/api) provides login events without exposing passwords, codes or addresses. The [server API guide](https://github.com/EpochcraftMC/QLogin/blob/update/qlogin-1.2.0/docs/api.md) includes Bukkit and mod examples.

```java
import epochcraft.cn.qlogin.Gate;

// At startup, open one Gate per data directory.
Gate gate = new Gate(dataDirectory);
AutoCloseable subscription = gate.onLogin(event -> {
    logger.info("Signed in via " + event.getMethod());
});

// For each connection, keep a separate session.
Gate.Session session = gate.connect(playerId, playerName, ipAddress);
```

1. Call `session.tick(sendMessage, disconnect, display)` on the host thread. Login listeners run there after all required factors succeed.
2. Before dispatching any player command, call `session.command(rawCommand, isAdmin)`. Consume it when this returns `true`. Only QLogin handles login, registration and recovery while locked. Derive operator status from server permissions.
3. Block protected actions including chat, movement and inventory use while `session.locked()` is true. Enforce access on the live connection. A global UUID lookup cannot authorize a connection.
4. Call `session.close()` on disconnect. Close subscriptions and `gate` at shutdown. Keep access locked on startup failure.

Run `./gradlew :core:test` before contributing. Remove private data from [issue reports](https://github.com/EpochcraftMC/QLogin/issues/new/choose). Released under the [MIT License](LICENSE).
