# Upgrade from QLogin 1.2.1 to 1.2.2

[中文](zh-CN/upgrade-1.2.2.md) · [Choose a package](support-matrix.csv) · [Test coverage](verification.md) · [Private reporting](../SECURITY.md)

This guide covers an upgrade to **1.2.2** on the same Minecraft version, loader, identity configuration and data directory. Rehearse on a private copy with disposable test accounts before scheduling maintenance. A 1.2.1 database opens in place. Do not run the migration importer on your own QLogin database.

## 1. Stop and save a restore point

1. Close player access at the proxy and backend. Finish or cancel outstanding maintenance and stop the server cleanly. Wait for the JVM to exit.
2. Record the Minecraft, server, loader, Java and QLogin versions, active identity policy, JAR filename and SHA-256. Keep the original 1.2.1 JAR.
3. Save the complete data directory under restricted access outside the running server. Include the one active database (`players.db`, `loginmod.db` or `qlogin.db`), its SQLite sidecars if present, **the matching `qlogin.key` if present**, `loginmod.json`, `lang/`, and any older settings and guides. Never copy an in-progress reset request or response into another installation. Save the proxy and host configuration separately.
4. Check file sizes and hashes on the backup. If an account has an encrypted factor and the key is missing, stop and recover the matching key before proceeding. A new key cannot decrypt those records. Keep backups, keys, import copies and logs out of public reports and distribution archives.

| Host | JAR location | Data to preserve |
| --- | --- | --- |
| Fabric, Quilt, Forge, NeoForge | `mods/QLogin-1.2.2-<loader>-<minecraft>.jar` | `config/loginmod/` |
| Paper, Leaf or Spigot | `plugins/QLogin-Paper-1.12.2-26.4.1-1.2.2.jar` | `plugins/QLoginPaper/` |

## 2. Install one matching JAR

Match the file, SHA-256, mapping and runtime to the [release matrix](support-matrix.csv). Move the old JAR outside the load path. Install one replacement. Keep the database filename and original key together. Start with access still closed. Check for duplicate providers, startup errors and key or database warnings. Never use a server hot reload to replace a JAR.

Run `qlogin status` and `qlogin doctor` at the server console. On a mod host retry once initialization finishes. Expect a readable database. For enrolled test accounts check that a sample decrypts. `config=legacy` is expected with unversioned JSON. Missing options inherit defaults in memory. Compare `loginmod.defaults-1.2.2.json` and `CONFIG-1.2.2.md` with the live files before changing anything. Leave existing values and custom translations in place. Unknown configuration versions require review. See [diagnostics](administration.md#diagnostics).

## 3. Verify before reopening

- Confirm the unchanged language, timeout, factor and identity settings. Verify forwarding, trusted ingress and access to the backend independently. A diagnostic sample cannot certify an entire database or a proxy.
- With a test account, register, sign out, reconnect and sign in again. Check an existing account using its original password, the next unused authenticator code and its expected email binding. Retest after a clean restart. Include an operator and an ordinary player.
- While locked, including with TOTP pending, verify that movement, riding and unrelated commands remain restricted. Verify normal use after all factors pass. Check logout and reconnect while riding. A fresh connection evaluates authentication again. Timeout recovery is disabled by default. Leave it off for the initial upgrade. Read the [identity requirements](integrations.md#one-time-timeout-recovery) before opting in.
- **Check logging before entering credentials.** Host logging can capture command arguments before a plugin sees them. Check the [server settings](administration.md#command-logging), proxy and auditing plugins even when a command is refused.
- Review [the private reset procedure](administration.md#private-password-reset). Old password arguments are refused. Use only disposable values to check host, proxy and audit logs. Do not put a password into an administrative command.
- For an **external provider only**, see [migration](migration.md). Keep public access closed and all players disconnected. A new, matching preview is required for each apply. MySQL requires a reviewed offline export. A SQL dump or MySQL data file cannot be used as AuthMe SQLite. Preserve the full stopped-server backup even when the importer makes its own snapshot.
- Compare `/account`, `/account password`, `/account logout` and their [compatible forms](command-design.md). Existing language files can retain the older, functional command hints. If you integrate with the API, handle the new `RECONNECT` login method.
- If you import accounts after upgrading, some new verifier formats can only be read by 1.2.2. Preserve the original source snapshot. A rollback must restore the previous database and key together.

## 4. Roll back if any check fails

Close access, stop the server and save the changed state separately. Restore the old JAR, matching host settings and the **entire original data directory** to an empty destination. Never overlay old SQLite sidecars or a key from a different backup. Check hashes against the restore point before restart. Verify the original account, TOTP, custom text, email binding, login and logout with restricted access. Reconcile registrations and changes made since the backup separately. Reopen only after the expected state is confirmed.

## Repeat the disposable upgrade drill

With JDK 25 and Python 3.10+ in the adapter source tree, provide two trusted server JARs for the same target. Verify both files against their own version's checksums first.

```sh
python tools/upgrade_test.py path/to/QLogin-1.2.1-fabric-1.21.11.jar path/to/QLogin-1.2.2-fabric-1.21.11.jar
```

The [fixture](../tests/UpgradeProbe.java) runs three separate JVMs in temporary directories. It registers a disposable player, checks logout and reconnect, adds encrypted test factors, saves a stopped backup, opens it with 1.2.2, checks old settings and language, signs in with both factors, previews and applies a sample import, then restores the original files by checksum. It reopens them with 1.2.1 and checks that the imported account is absent. Expect `PASS baseline`, `PASS upgrade`, `PASS restore` and both JAR hashes. The drill does not start a game server or read live player data.
