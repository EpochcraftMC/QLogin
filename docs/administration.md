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
| `loginmod.defaults-1.2.2.json` | Reference defaults for comparison. |
| `CONFIG-1.2.2.md` | Offline configuration guide. |
| `lang/*.json` | Language files and optional custom overrides. |
| `players.db`, `loginmod.db` or `qlogin.db` | One SQLite account database. |
| `qlogin.key` | Created when saving protected account data. Required to decrypt email addresses and authenticator secrets. |

Restrict the directory to the server account. Back up the entire directory while the server is stopped. Keep a separate protected copy of the key.

When `qlogin reload` succeeds, pending email and authenticator enrollment, recovery codes sent by email, reset requests, migration previews and timeout recovery state are cleared. Ask players to start any unfinished enrollment again. Existing bindings remain active. A failed reload keeps the previous settings.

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
| `qlogin doctor` | Inspect database and key readability and current identity policy. See [diagnostics](#diagnostics). |
| `qlogin reload` | Reload settings and language files. |
| `qlogin info <player>` | Check account dates, UUID and whether factors exist. |
| `qlogin lock <player>` | Require sign-in again on all active connections for the account. |
| `qlogin reset <player>` | Console only. [Prepare or confirm a private local reset](#private-password-reset). |
| `qlogin unregister <player>` | Delete the account and its factors, then disconnect the player. Back up first. |
| `qlogin clear2fa <player>` | Console only. Remove an authenticator and disconnect the account after independently verifying ownership. |
| `qlogin migrate preview <source>` | Console only. [Review an import](migration.md) with all players disconnected. |
| `qlogin migrate apply <source>` | Console only. Back up the destination and import eligible records. |

A password reset keeps an existing authenticator. Reserve `unregister` for intentional deletion. Use `lock` for a temporary sign-out. Review [optional integrations](integrations.md) before enabling automatic identity or email recovery.

## Private password reset

1. Verify ownership outside Minecraft. Use a private host terminal and run the helper as the server account. Keep this data directory accessible only to that account. Stop if you cannot reach a private terminal.
2. In the **server console**, enter `qlogin reset Alex`. One pending request is allowed per server. The alias `resetpassword` has the same restrictions. Never append a password.
3. In a **separate terminal** in the server root, run the matching command below. Replace the example filename and player. The helper accepts only the data directory and the exact requested name. It reads the new password twice with terminal echo disabled.

```sh
java -cp plugins/QLogin-Paper-1.12.2-26.4.1-1.2.2.jar epochcraft.cn.qlogin.PasswordReset plugins/QLoginPaper Alex
```

```sh
java -cp mods/QLogin-1.2.2-fabric-1.21.11.jar epochcraft.cn.qlogin.PasswordReset config/loginmod Alex
```

4. Within five minutes of step 2, repeat `qlogin reset Alex` in the **server console**. Verify the success response. QLogin disconnects all of Alex's sessions, retains the authenticator and invalidates the request. If the helper failed, a pending response alone does not change the password.
5. Transfer the password privately outside chat. Have the owner sign in and choose their own password using a channel whose logging policy has been checked. If that is unavailable, defer the operation.

The helper stores a one-time response containing a salted password verifier in the protected data directory. Treat both `.qlogin-reset-*` files as confidential. Exclude them from copies. The service removes them on consumption, expiry or shutdown and drops stale requests on startup. Restarting invalidates an unfinished request. The helper refuses redirected input. No client mod is needed.

### Command logging

Paper can log the original player command before QLogin receives its event. Check `commands.log` in `spigot.yml` on Paper 1.21.11 and `logging.command-execution` in `config/paper-global.yml` on Paper 26.4.1. Review the impact on server auditing, disable sensitive command logging, restart and check with disposable values. The local Velocity 4.4.2 test used `log-command-executions = false` under `[advanced]` in `velocity.toml`. Inspect proxy plugins, console recorders, earlier listeners and client history separately. This applies to player login, registration, recovery, email and TOTP commands. QLogin cannot erase copies recorded upstream.

## Diagnostics

Run `qlogin doctor` in the console or as a signed-in administrator. The first probe checks that both account tables can be read. `db=readable` does not certify the integrity of every row. The key check reads a fresh copy of the key from disk for one encrypted record, when available. It creates no key or account.

| Value | Meaning and next step |
| --- | --- |
| `unused` or `readable-unused` | No encrypted factor row was found. A missing key can be normal. |
| `sample-ok` | A sample could be decrypted. Keep backing up the key. |
| `missing-restore-backup`, `check-backup` or `unchecked` | Stop maintenance. Inspect file access and restore a matching backup before proceeding. |
| `proxy=external-unverified` | QLogin has no proxy trust list. Verify authentication, forwarding and backend isolation on the actual host. |

The report also shows active first-factor policy, enrollment and mail switches. Enrollment controls new authenticators only. Test preview read-only behavior using a disposable source separately.

A new configuration uses `"config-version": 1`. An unversioned file shows `config=legacy` and inherits missing defaults in memory. Existing JSON, translations and older guides remain untouched. An unknown version blocks startup or rejects reload. Correct it using the matching server version and backup. Use the new reference files when comparing options.

## Account menu and timeout policy

Signed-in players use [`/account`](command-design.md) for password, mail, authenticator and sign-out actions. Existing language files remain in place. If they describe older command forms, keep those aliases or update the custom text manually. Both forms reach the same checks. Console-only operations stay off in-game help and completion.

`reconnect_grace_minutes` accepts an integer from 0 to 5, default 0. `reconnect_trusted_direct` defaults to false. Read the [network and second-factor requirements](integrations.md#one-time-timeout-recovery) before enabling either setting. Use `qlogin doctor` to see the policy. A reload invalidates existing opportunities.
