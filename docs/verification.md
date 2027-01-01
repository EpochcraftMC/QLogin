# QLogin 1.2.0 verification

[Guides](README.md) · [Support matrix](support-matrix.csv) · [Packaged JVM checks](runtime-checks.csv) · [Paper API checks](paper-api.csv)

The [release build](https://github.com/EpochcraftMC/QLogin/actions/runs/53081961887) completed all 182 jobs on [the tested source](https://github.com/EpochcraftMC/QLogin/commit/89d380d918963a4192a61a2b62a770eaf2b7cff2). The build covers 54 Minecraft versions and 180 distinct server files. Each row of the support matrix links to its own job. Subsequent changes on the release branch update documentation and verification records.

| Target | Files | Checks performed |
| --- | ---: | --- |
| Fabric | 54 | Pinned compilation, authentication tests and real loader pre-launch |
| Quilt | 54 | Pinned compilation, authentication tests and real loader pre-launch |
| Forge through 1.16.5 | 13 | Pinned compilation, authentication tests, Java 8 class and event signature checks |
| Later Forge and NeoForge | 58 | Pinned compilation, authentication tests and FML pre-launch |
| Paper and Spigot | 1 | Shaded plugin tests, 75 referenced Bukkit members checked against each of 53 APIs |
| **Total** | **180** | **184 packaged JVM checks, including five Java runtimes for Paper** |

## What was checked

- The [standalone core](https://github.com/EpochcraftMC/QLogin/actions/runs/53083445225) uses the same source tree. Its 34 tests passed on Java 8, 17, 21 and 25. They cover authentication, timeouts, command handling, TOTP, email challenges, configuration, migration, backups and transaction rollback.
- The packaged tests exercised every mod on the game Java runtime listed in the matrix. They checked registration, login, logout, reconnects, pre-login command restrictions, operator permission checks, login events, SQLite persistence, two legacy mod schemas and BCrypt upgrades. Optional provider tests used Geyser and Floodgate test doubles.
- The pre-launch checks verified that the expected connection and command mixins were applied by the real loaders and that SQLite and the BCrypt libraries loaded. The probes exited before world startup and are excluded from the releases. Legacy Forge uses its event adapter and a separate signature check.
- The released Paper JAR came directly from the successful Actions job. It was checked locally on Java 8, 16, 17, 21 and 25. There is no separate Spigot 1.16 API artifact in the verification set. Use the Java runtime required by your actual server.
- Sixteen local SMTP protocol checks covered the Paper and Forge 1.12.2 JARs on Java 8 and 25. A loopback mail server verified implicit TLS with AUTH PLAIN, STARTTLS with AUTH LOGIN and a UTF-8 test message. Certificate host mismatches and missing STARTTLS support were rejected.

## Matching downloads to build logs

Use the `sha256` column to verify the exact downloaded bytes. The `contents_sha256` column matches the `CONTENTS` line in the linked CI job. The latter hashes the sorted entry names and uncompressed entry digests to account for different ZIP compressors. The Paper check also normalizes line endings on selected text resources. All 180 content digests matched their jobs.

## Build fixes

- [The first build](https://github.com/EpochcraftMC/QLogin/actions/runs/53079139045) exposed an optional SQLite logging conflict on Quilt 1.17 and 1.17.1. Those two packages now use the driver's built-in JDK logging backend. Both passed actual Quilt pre-launch checks.
- [The second build](https://github.com/EpochcraftMC/QLogin/actions/runs/53080463221) passed after retrying three dependency rate limits. The final workflow downloads the common Maven inputs once and verifies their locked checksums before compilation.
- The [previous release](https://github.com/EpochcraftMC/QLogin/tree/1.1.0/docs) retains historical build investigations and support for older targets.

## Coverage limits

Pre-launch and API checks cannot establish compatibility with every server fork, proxy, plugin or mod combination. These checks did not include live players, a Bedrock client, a production proxy, a real online-mode account handshake or external mailbox delivery. Test the intended configuration privately and keep a complete backup before upgrading a production server.
