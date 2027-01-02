# QLogin 1.2.1 candidate verification

[中文验收指南](zh-CN/verification.md) · [Upgrade and rollback](upgrade-1.2.1.md) · [Security checks and limitations](acceptance.md)

This is an unreleased candidate. [GitHub Actions](https://github.com/EpochcraftMC/QLogin/actions/runs/53261709549) completed **182 of 182 jobs** on [commit 9952a420a](https://github.com/EpochcraftMC/QLogin/commit/9952a420a05421e2477ed0817a447f0871b2db35). The [1.2.0 verification notes](https://github.com/EpochcraftMC/QLogin/blob/1.2.0/docs/verification.md) describe the published baseline.

## Choose the right evidence

1. Match the exact game and loader in the [support matrix](support-matrix.csv). The shared plugin has a separate [per-version API table](paper-api.csv). A blank live environment means a login was not verified on that build.
2. Look for the same file and SHA-256 in [server checks](server-checks.csv). Each row represents a completed local player test on the listed host. The client, proxy, runtime and scope are recorded separately. A loader pre-launch or an API check alone provides no in-world evidence.
3. Compare the exact local file with the `sha256` column. Stop if the values differ. The other two digests are useful for comparing builds and cannot replace this check.

| Platform | Files | Local server builds with player checks | Additional coverage |
| --- | ---: | ---: | --- |
| Fabric | 54 | 35 | Loader pre-launch and mixin checks |
| Quilt | 54 | 34 | Loader pre-launch and mixin checks |
| Forge | 46 | 30 | 13 legacy Java 8 checks and 33 FML pre-launch checks |
| NeoForge | 25 | 17 | 25 FML pre-launch checks |
| Paper / Leaf | 1 | 11 Paper, 2 Leaf | 53 Spigot APIs, 81 referenced members each |

The live checks cover 116 of 179 mod packages, 11 Paper builds and 2 Leaf builds. 27 mod targets used a local Velocity connection with protocol translation and no identity forwarding. Paper versions without a completed player check are 1.14.1, 1.14.2, 1.14.3, 1.14.4, 1.15, 1.15.1, 1.15.2, 1.16, 1.16.1, 1.16.2, 1.16.3, 1.16.4, 1.17, 1.18, 1.18.1, 1.19, 1.19.1, 1.19.2, 1.19.3, 1.19.4, 1.20, 1.20.1, 1.20.2, 1.20.3, 1.20.4, 1.20.5, 1.20.6, 1.21, 1.21.2, 1.21.3, 1.21.4, 1.21.5, 1.21.6, 1.21.7, 1.21.8, 1.21.9, 1.21.10, 26.1, 26.1.1, 26.1.2, 26.2, 26.3, 26.4. Standalone Spigot has API coverage only.

## Verify a file

Run one of the following commands in the extracted folder, replacing the example filename as needed. The archive includes `SHA256SUMS.txt` with relative paths.

```powershell
Get-FileHash -Algorithm SHA256 -LiteralPath '.\Fabric\QLogin-1.2.1-fabric-1.21.1.jar'
```

```sh
sha256sum -c SHA256SUMS.txt
```

The 179 local mod JARs have different compressed bytes from their corresponding CI builds. Every uncompressed resource and class matched by name and digest. The Paper JAR came from the [Paper job](https://github.com/EpochcraftMC/QLogin/actions/runs/53261709549/job/164942018925) and matched its full file hash. All runtime, server and upgrade evidence is associated with the local JAR digest.

| Column | Meaning |
| --- | --- |
| `sha256` | Hash of the exact JAR in the candidate archive |
| `ci_jar_sha256` | Hash of the JAR produced by the linked Ubuntu job |
| `contents_sha256` | The job's `CONTENTS` digest. Hash the sorted ZIP entry names, each followed by a zero byte and the 32-byte SHA-256 of its contents. The [Paper checker](../paper/check.py) ignores directories and normalizes CRLF in selected text files. |

## Authentication and server tests

The [local walkthrough](acceptance.md) covers each issue separately. The tests used disposable profiles and loopback-only servers. Common states included a locked connection, a completed sign-in, logout, reconnect after riding a minecart, an operator waiting for TOTP and the same operator after TOTP. Each state exercised a minecart, boat and horse. The exact observation method varies across server versions. A plugin can request a mount even when the resulting passenger list stays empty. The Paper fixture checks both the player and the entity.

The loopback plugin fixture checked 1,872 event dispatches across 13 builds. Two event orderings covered 12 event types in each of the six states. The fixture also checked 42 real glass break attempts on builds that expose `Player.breakBlock`. On Paper 1.12.2, 1.13.1, 1.13.2, 1.13, 1.14, 1.16.5, block breaking was tested only by dispatching events. A separate Paper 1.17.1 test attached a locked rider before the minecart was tracked. The tick check removed the rider and verified the passenger list, position and inventory. Additional client block interactions, position and inventory snapshots were checked on Fabric 1.21.1, Forge 1.21.1, NeoForge 1.21.1, Quilt 1.21.1.

The 1.21.11 Paper and Leaf runs included Geyser and Floodgate with a Java test player. The 26.x stack used the client and protocol translation shown in the server table. We have no native Bedrock account test, production proxy forwarding check or live online-mode identity verification. A real operator should repeat the [integration checks](integrations.md) with their own trusted ingress. Same-IP reconnect grace is deferred.

## Regression and rollback

- [184 packaged JVM checks](runtime-checks.csv) cover 179 mod JARs on their target runtimes and the shared Paper JAR on Java 8, 16, 17, 21 and 25. The core suite passed 53 tests on each of Java 8, 17, 21 and 25. Seven Paper unit tests passed in CI.
- [180 upgrade and restore drills](upgrade-checks.csv) each used three separate Java processes. A stopped snapshot includes the database, matching key when present, settings and language files. Restore the old binary and the complete old data snapshot together.
- Sixteen loopback SMTP checks used the Paper and 1.12.2 Forge packages on Java 8 and 25. The tests covered implicit TLS, STARTTLS, a message with non-ASCII text, hostname mismatch and an absent STARTTLS capability. No external mailbox was used.
- [Migration scope](migration-sources.md) records 13 investigated sources. Fifteen local AuthMe registration and import checks exercised three offline SQLite password formats on five targets. They do not cover remote MySQL, proxy identity conversion or automatic second-factor transfer.
- The [private reset](administration.md#private-password-reset) uses a separate terminal. All four 1.21.11 mod hosts and Paper 1.21.11 also passed a reset through a loopback Velocity proxy with command logging off. The old connection ended and TOTP was still required on reconnect. Host command logs can still record raw commands. Test with disposable values. Report security problems [privately](../SECURITY.md).

## Run a local acceptance test

Use a fresh directory with a loopback bind and disposable data. Start with the [upgrade drill](upgrade-1.2.1.md), then run the server's `qlogin doctor` and check the result with a normal player. On a non-production world test registration, logout, sign-in and reconnect. Repeat with a second factor and an operator. On each locked connection, test a vehicle, an unrelated command, a command alias and a block change. Confirm normal play once authentication completes. Verify that a migration preview leaves the source and destination unchanged, then restore the saved snapshot and original JAR.

When reporting a failure include the exact hash, Java runtime, server build, relevant loader and bridge versions, player role, authentication stage, observed outcome and expected result. Redact identities, secrets and addresses. Never attach account databases or keys.
