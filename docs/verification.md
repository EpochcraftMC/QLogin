# Verify a QLogin 1.2.2 candidate

[简体中文](zh-CN/verification.md) · [Issue acceptance](acceptance.md) · [Upgrade and rollback](upgrade-1.2.2.md) · [Historical 1.2.1 results](https://github.com/EpochcraftMC/QLogin/blob/1.2.1/docs/verification.md)

## Choose the right build

The [1.2.2 build](https://github.com/EpochcraftMC/QLogin/actions/runs/53306199048) at [`7614ee9`](https://github.com/EpochcraftMC/QLogin/commit/7614ee91a9d8425829368f875feda48d8a147dd1) compiled 179 mods and the shared plugin. No tests ran in this build.

Use `QLogin-packages` for a build-only run or `QLogin-tested-packages` for a run with tests. Download the artifact from a successful [development branch run](https://github.com/EpochcraftMC/QLogin/actions?query=branch%3Aupdate%2Fqlogin-1.2.2). Check the commit and run URL in `BUILD-INFO.json`. A full build has `coverage` set to `all`, 180 server packages and a `QLogin-1.2.2-all.7z` archive. A sample contains fewer JARs. The separate `QLogin-core` library is for developers.

Extract the archive into a new folder and install **one** matching JAR. The tables bundled with that archive apply to those exact files. Repository tables may describe another run. When comparing builds, match the SHA-256 first.

When `build_only` is `true` in `BUILD-INFO.json`, only the support matrix and file digests are populated. The four test tables contain headers only. The counts and checks below describe full builds with testing enabled.

| Evidence | Full build with tests | How to read it |
| --- | ---: | --- |
| [Support matrix](support-matrix.csv) | 180 JARs | Check game, loader, mapping, Java, CI result and SHA-256. A shared plugin covers several Minecraft versions. |
| [Runtime checks](runtime-checks.csv) | 184 rows | One Java runtime per mod package. The same Paper JAR runs on Java 8, 16, 17, 21 and 25. |
| [Upgrade and restore](upgrade-checks.csv) | 180 pairs | Original published 1.2.1 file and its candidate replacement. Three separate JVMs exercise the stopped snapshot on Java 25. |
| [Spigot API references](paper-api.csv) | 53 artifacts | Each row checks the referenced API members against a pinned Spigot API. There is no separate 1.16 API row. |
| [Server checks](server-checks.csv) | Varies by run | One row for each completed player walkthrough. A row identifies a host build, Minecraft version, JAR, Java, client, route and observations. |

Fabric and Quilt also load the candidate through the server loader up to pre-launch. Forge and NeoForge compile against pinned game and loader APIs. For 26.4 and 26.4.1 the mod checks exercise the command tree against the game classes. Look for the exact game and host combination in the server table before assuming a player joined. The mod counts for a full build are 54 Fabric, 54 Quilt, 46 Forge and 25 NeoForge.

## Check the bytes

The outer artifact includes `ARCHIVE-SHA256.txt` for the 7z archive. Inside the archive `SHA256SUMS.txt` covers the installed JARs, with relative paths. On Windows, compare the printed value for your chosen file with its entry.

```powershell
Get-FileHash -Algorithm SHA256 -LiteralPath '.\Fabric\QLogin-1.2.2-fabric-1.21.11.jar'
```

On Linux, run this in the extracted folder.

```sh
sha256sum -c SHA256SUMS.txt
```

Do not install files with an unexpected digest. The [packager](../tools/ci_bundle.py) separates shared native libraries during transfer, then reconstructs each complete JAR and compares it to the original build digest before archiving. The [world record check](../tools/world_manifest.py) verifies the run, commit, filename, host, stages and digest against those same bytes.

## What the world records show

The [walkthrough](../tests/loopback/world.py) uses temporary GitHub Actions servers bound to the loopback interface, offline Java test accounts and a scripted Mineflayer client. A row covers console checks and six player states. Each state checks command access and three vehicles. The method varies by game version. See `mount_observation` for client samples, server passenger queries or the Bukkit fixture. For a signed-in player, `ordinary_list` distinguishes the server’s own command permission decision from a successful list response. A zero in `world_breaks` means dispatch-only coverage. A blank means this check does not apply to the mod adapter.

A route containing Velocity uses protocol translation with identity forwarding disabled. The client version in such a row differs from the server version. It does not prove native client or proxy identity compatibility. The test records do not establish successful Mojang authentication, a native Bedrock session, real Floodgate forwarding or compatibility with every auditing plugin. Review [integration requirements](integrations.md) before enabling identity features.

A successful private reset requires hidden terminal input, absence of the new value from the observed logs and termination of the old connection. The two host logging columns refer to other disposable player inputs and a harmless rejected command marker. Paper and Leaf run with `commands.log` disabled. External logging and client history remain outside QLogin's control.

## Before deployment

Use [the rollback guide](upgrade-1.2.2.md) on a stopped copy. Match the original identity configuration, verify the data directory and key, and test ordinary players and administrators separately. Keep a copy of the original JAR. Compare login, logout, command restrictions, email, time-based codes and permissions against your own deployment. Stop if the owner, case or UUID of any imported account is uncertain.

Report a normal compatibility problem with the JAR digest, host build, Java version, loader, client route and the affected step. Use [private reporting](../SECURITY.md) for security concerns. Omit all player identifiers, addresses, passwords, codes, databases and keys.
