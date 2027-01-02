# QLogin 1.2.0 guides

[简体中文教程](zh-CN/README.md) · [Server downloads](https://github.com/EpochcraftMC/QLogin/releases) · [Report a problem](https://github.com/EpochcraftMC/QLogin/issues/new?template=bug_report.yml)

QLogin runs on the Minecraft server. A player sees a title, a command hint and a countdown. After the player completes the required steps, QLogin unlocks that connection. A client mod is unnecessary.

## Start here

| I want to… | Open this guide |
| --- | --- |
| Pick a JAR, install it, update a 1.1 server or roll back | [Installation and upgrades](installation.md) |
| Sign in, add an authenticator or recover my password | [Player guide](players.md) |
| Change the language, countdown or account policy | [Server administration](administration.md) |
| Set up SMTP, online-mode Java, Geyser or Floodgate | [Optional integrations](integrations.md) |
| Move from AuthMe or a different login provider | [Migration walkthrough](migration.md) |
| Handle a login event in my plugin or mod | [Developer API](api.md) |
| Diagnose startup, sign-in or delivery problems | [Troubleshooting](troubleshooting.md) |

## First sign-in

1. Download one server JAR from [Releases](https://github.com/EpochcraftMC/QLogin/releases). For a mod, match both the loader and the exact game version. For Paper or Spigot, use the shared plugin.
2. Follow [installation](installation.md), then start the server with access limited to your test group.
3. Join with a regular test account. The registration title should show `/register <password> <confirm>`. Use a disposable, unique test password.
4. Sign out with `/logout`. Check that regular commands remain locked until `/login <password>` succeeds.
5. Run `qlogin status` in the server console. Confirm that the authenticated count reflects the test account.

## References

- The [configuration reference](../core/src/main/resources/qlogin/CONFIG.md) describes every setting in `loginmod.json`. The same guide is created as `CONFIG-1.2.1.md` in the server's data directory.
- The [support matrix](https://github.com/EpochcraftMC/QLogin/blob/update/qlogin-1.2.0/docs/support-matrix.csv) lists every JAR, game version and loader. The [verification notes](https://github.com/EpochcraftMC/QLogin/blob/update/qlogin-1.2.0/docs/verification.md) describe what the tests cover.
- The [release branch](https://github.com/EpochcraftMC/QLogin/tree/update/qlogin-1.2.0) includes the platform adapters and packaging tools. The [default branch](https://github.com/EpochcraftMC/QLogin) contains the standalone Java core and these guides.

Keep account data private. Remove passwords, codes, email addresses, player identifiers, IP addresses, key files and database contents from public reports.
