# QLogin 1.2.1 candidate guides

[简体中文教程](zh-CN/README.md) · [Server downloads](https://github.com/EpochcraftMC/QLogin/releases) · [Report a problem](https://github.com/EpochcraftMC/QLogin/issues/new?template=bug_report.yml)

**Unreleased.** Use the [1.2.0 guides](https://github.com/EpochcraftMC/QLogin/tree/1.2.0/docs) for the published version.

QLogin runs on the Minecraft server. A player sees a title, a command hint and a countdown. After the player completes the required steps, QLogin unlocks that connection. A client mod is unnecessary.

## Start here

| I want to… | Open this guide |
| --- | --- |
| Upgrade 1.2.0 and test rollback | [1.2.1 upgrade drill](upgrade-1.2.1.md) |
| Review what was tested | [Verification](verification.md) · [Known limits](acceptance.md) · [Source compatibility](migration-sources.md) |
| Pick a JAR, install it, update a 1.1 server or roll back | [Installation and upgrades](installation.md) |
| Sign in, add an authenticator or recover my password | [Player guide](players.md) |
| Change the language, countdown or account policy | [Server administration](administration.md) |
| Set up SMTP, online-mode Java, Geyser or Floodgate | [Optional integrations](integrations.md) |
| Move from AuthMe or a different login provider | [Migration walkthrough](migration.md) |
| Handle a login event in my plugin or mod | [Developer API](api.md) |
| Diagnose startup, sign-in or delivery problems | [Troubleshooting](troubleshooting.md) |

## First sign-in

1. Choose one candidate JAR from the [support matrix](support-matrix.csv). For a mod, match both the loader and the exact game version. For Paper or Spigot, use the shared plugin.
2. Follow [installation](installation.md), then start the server with access limited to your test group.
3. Join with a regular test account. The registration title should show `/register <password> <confirm>`. Use a disposable, unique test password.
4. Sign out with `/logout`. Check that regular commands remain locked until `/login <password>` succeeds.
5. Run `qlogin status` and `qlogin doctor` in the server console. Confirm that the authenticated count reflects the test account.

## References

- The [configuration reference](../core/src/main/resources/qlogin/CONFIG.md) describes every setting in `loginmod.json`. The same guide is created as `CONFIG-1.2.1.md` in the server's data directory.
- The [support matrix](support-matrix.csv) lists every JAR, game version and loader. The [verification notes](verification.md) describe what the tests cover. See the [server checks](server-checks.csv) for the host, Java client, connection path and test method.
- The [candidate branch](https://github.com/EpochcraftMC/QLogin/tree/update/qlogin-1.2.1) includes the platform adapters and packaging tools. The [default branch](https://github.com/EpochcraftMC/QLogin) contains the standalone Java core and the published guides.

Use [private reporting](../SECURITY.md) for security concerns. Keep account data private. Remove passwords, codes, email addresses, player identifiers, IP addresses, key files and database contents from public reports.
