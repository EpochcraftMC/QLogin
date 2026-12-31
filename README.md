# QLogin

[![Core CI](https://github.com/EpochcraftMC/QLogin/actions/workflows/build.yml/badge.svg?branch=main)](https://github.com/EpochcraftMC/QLogin/actions/workflows/build.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)

QLogin provides server-side registration, sign-in and password management for Minecraft servers.

**[Download QLogin from Releases](https://github.com/EpochcraftMC/QLogin/releases/latest)** · [Report a bug](https://github.com/EpochcraftMC/QLogin/issues/new?template=bug_report.yml) · [Request a feature](https://github.com/EpochcraftMC/QLogin/issues/new?template=feature_request.yml)

## Install on a server

Choose **one JAR** from the release table that matches your server. Stop the server, back up your QLogin data and replace the old JAR before restarting. Players can join without installing anything on the client.

| Server | Install location |
| --- | --- |
| Fabric, Quilt, Forge or NeoForge | Put the matching mod JAR in `mods/`. |
| Paper or Spigot | Put the plugin JAR in `plugins/`. |

The release notes list supported combinations and downloads. To inspect the platform adapters for the published packages, see the [release source](https://github.com/EpochcraftMC/QLogin/tree/1.1.0).

## Build the authentication core

The `main` branch contains [`core`](core), a standalone Java library for server integrations. It handles account storage, sign-in, session timeouts, command restrictions and password changes. It has no game or loader dependencies. Use the server downloads above for installation.

Run the Gradle wrapper with JDK 17 or newer. The library targets Java 8.

```sh
./gradlew :core:build
```

On Windows, run `.\gradlew.bat :core:build`. The library and source JARs appear in `core/build/libs/`. The library uses Gson and SQLite JDBC at runtime. Include the dependencies declared in [core/build.gradle](core/build.gradle) when embedding it.

## Integrate the library

SQLite JDBC loads a native library. On JDK 24 and later, applications that put the driver on the classpath may see a native access warning. The test JVM grants that access explicitly. For deployment, follow your host's native access policy.

Open one `Gate` per data directory at startup. Create a fresh `Gate.Session` per connection using the identity and address supplied by the server.

```java
Gate gate = new Gate(dataDirectory);
Gate.Session session = gate.connect(playerId, playerName, ipAddress);
```

- Call `session.tick(sendMessage, disconnect)` regularly on the server thread. Both callbacks accept a string.
- Pass **every** player command to `session.command(rawCommand, isAdmin)` before dispatch. Stop processing when it returns `true`. Obtain administrator permissions from the server.
- Block chat, movement and other protected actions while `session.locked()` is true. Before sign-in, the core accepts only `/login` (`/log`, `/l`) and `/register` (`/reg`), even for administrators.
- Call `session.close()` on disconnect and `gate.close()` on server shutdown. If startup fails, keep protected actions disabled.

The core creates `loginmod.json` and uses `players.db` for new installations. English is the default language. Set `language` to `zh_cn` for Simplified Chinese. Back up the entire directory before migrating. An existing `loginmod.db` is supported, and the core refuses to open two databases in the same directory. Successful sign-in upgrades legacy password records.

## Contributing

Run the tests with `./gradlew :core:test` before submitting a change. Use [GitHub Issues](https://github.com/EpochcraftMC/QLogin/issues/new/choose) for bugs and feature requests. Remove credentials, IP addresses and player identifiers from reports. Keep account databases private.

Released under the [MIT License](LICENSE).
