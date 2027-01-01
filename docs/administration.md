# Server administration

[Guides](README.md) · [Every configuration key](../core/src/main/resources/qlogin/CONFIG.md) · [中文](zh-CN/README.md)

## Locate the active files

| Platform | Data directory |
| --- | --- |
| Fabric, Quilt, Forge, NeoForge | `config/loginmod/` |
| Paper or Spigot | `plugins/QLoginPaper/` |

| File | Purpose |
| --- | --- |
| `loginmod.json` | Active configuration. Edit this file in UTF-8. |
| `loginmod.defaults-1.2.json` | Reference defaults for comparison. |
| `CONFIG-1.2.md` | Offline configuration guide. |
| `lang/*.json` | Language files and optional custom overrides. |
| `players.db`, `loginmod.db` or `qlogin.db` | One SQLite account database. |
| `qlogin.key` | Created when saving protected account data. Required to decrypt email addresses and authenticator secrets. |

Restrict the directory to the server account. Back up the entire directory while the server is stopped. Keep a separate protected copy of the key.

## Change the language and countdown

The following example enables Simplified Chinese and gives players 90 seconds to complete all factors. Merge the keys into the existing JSON object. Preserve your other values.

```json
{
  "language": "zh_cn",
  "login_timeout_seconds": 90,
  "kick_on_timeout": true,
  "show_title": true,
  "show_action_bar": true,
  "show_countdown_bar": true,
  "reminder_seconds": 10
}
```

1. Save the file with double quotes, without comments or trailing commas.
2. Run `qlogin reload` in the console. A failed reload keeps the last working settings.
3. Reconnect using a test account. Check the title, command hint and remaining time. Set `reminder_seconds` to `0` to silence repeating chat reminders.

A zero timeout or a disabled `kick_on_timeout` leaves unauthenticated players locked without a deadline. The default failure limit is five attempts per account and IP. The default cooldown is 300 seconds. A shared proxy address can cause several users to share one limit.

## Create a custom translation

Create `lang/my_server.json` in the data directory. Start with a few overrides or copy the generated English file for the full list.

```json
{
  "ui.login": "Welcome to the server",
  "ui.login_hint": "/login <password>",
  "ui.countdown": "%d seconds remaining",
  "ui.welcome": "Welcome back, %s",
  "command.blocked": "Please complete sign-in first."
}
```

Set `"language": "my_server"` in `loginmod.json` and reload. Leave off the filename extension in the language setting. Preserve the number and order of substitutions. Use `%d` for an integer, `%s` for a string and `%%` for a percent sign. Missing custom entries use English.

## Manage players from one command

Use `qlogin` without a leading slash in the server console. Signed-in operators use `/qlogin` in game. Paper checks `qlogin.admin`. Mod adapters require the highest command permission. The old `loginmod` alias remains available.

| Console command | Effect |
| --- | --- |
| `qlogin status` | Show authenticated and connected counts. |
| `qlogin reload` | Reload settings and language files. |
| `qlogin info <player>` | Check account dates, UUID and whether factors exist. |
| `qlogin lock <player>` | Require sign-in again on all active connections for the account. |
| `qlogin reset <player> <new-password>` | Set a new password and lock active connections. Protect command history. |
| `qlogin unregister <player>` | Delete the account and its factors, then disconnect the player. Back up first. |
| `qlogin clear2fa <player>` | Console only. Remove an authenticator and disconnect the account after independently verifying ownership. |
| `qlogin migrate preview <source>` | Console only. [Review an import](migration.md) with all players disconnected. |
| `qlogin migrate apply <source>` | Console only. Back up the destination and import eligible records. |

A password reset keeps an existing authenticator. Reserve `unregister` for intentional deletion. Use `lock` for a temporary sign-out. Review [optional integrations](integrations.md) before enabling automatic identity or email recovery.
