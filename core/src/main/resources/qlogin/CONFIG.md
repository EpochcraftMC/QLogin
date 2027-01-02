# QLogin 1.2 configuration

QLogin uses one UTF-8 JSON file, `loginmod.json`. Edit that file and run `qlogin reload` in the console. A failed reload keeps the previous settings. Reconnect to test identity changes. The versioned defaults file and this guide are references. Old JSON and translations are kept as written. Copy new options from `loginmod.defaults-1.2.1.json` as needed. Use JSON booleans, decimal integers and double-quoted strings. Omit comments and trailing commas.

The mod directory is `config/loginmod`. The Paper directory is `plugins/QLoginPaper`. Paper copies the old timeout, attempt limit and password lengths from `config.yml` once when no JSON exists. Existing Paper installations start in Chinese. New installations start in English.

New files use `"config-version": 1`. An older JSON file without the marker keeps its values and inherits defaults for missing options in memory. Unknown versions are rejected. The original files, old reference guide and translations are left in place. Consult `CONFIG-1.2.1.md` for the current reset procedure.

## Access and session limits

| Key | Default | Behavior |
| --- | --- | --- |
| `login_timeout_seconds` | 60 | Seconds allowed for registration, login and all required factors combined. Zero removes the deadline. |
| `kick_on_timeout` | true | Disconnect at the deadline. Turning it off keeps the player locked indefinitely. |
| `max_login_attempts` | 5 | In-memory limit per account and source IP. Applies across reconnects and to incorrect security codes. Zero removes this protection. |
| `ban_duration_seconds` | 300 | Cooldown since the last failure, minimum one second. A server restart clears these temporary limits. |
| `password_min_length` | 8 | Minimum length for new passwords. Existing passwords can still be verified. |
| `password_max_length` | 64 | Upper bound for new passwords, at most 256. Older clients may have shorter command limits. |

Use a distinct server password with no spaces. Keep credentials out of screenshots, command logs and support requests. Check host, proxy and plugin command logging before going live. Server-side authentication alone cannot provide transport encryption on offline connections. A proxy that hides client addresses makes players share one IP limit.

## Screen and language

| Key | Default | Behavior |
| --- | --- | --- |
| `language` | `en_us` | Read `lang/<language>.json`. Built-in files include `en_us` and `zh_cn`. |
| `show_title` | true | Display a title and subtitle for registration, sign-in, second factor and success. |
| `show_action_bar` | true | Display time remaining. Without a deadline, show a waiting message. |
| `show_countdown_bar` | true | Draw a twelve-segment progress meter. It turns red at ten seconds. |
| `reminder_seconds` | 10 | Chat reminder interval while locked. Set to zero to keep just the initial message. |

To make a translation, copy `lang/en_us.json` to a new file such as `lang/my_server.json` and set `language` to `my_server`. Missing keys fall back to English. Keep the original format arguments such as `%s` for a string and `%d` for a number. Use `%%` for a literal percent sign and `§` for Minecraft colors. Keys beginning with `ui.` control the screen.

## Online accounts and Bedrock

| Key | Default | Behavior |
| --- | --- | --- |
| `premium_auto_login` | false | Accept the server's online-mode Java identity as the first factor. Requires an authenticated server and a Java profile UUID. |
| `floodgate_auto_login` | false | Accept only a matching player returned by the local Floodgate API as the first factor. |
| `require_verified_identity` | false | Reject connections without either a verified Java profile or a local Floodgate identity. This can lock out offline users. |
| `totp_enrollment` | true | Allow new authenticator setup. Existing second factors remain required when disabled. |

Use the server's real online mode for Java authentication. Do not enable automatic sign-in where another integration replaces or fabricates profile information. Offline backends behind proxies cannot establish online identity from a forwarded name alone. Geyser players can use ordinary commands. Geyser detection alone grants no exemption. Install Floodgate on the backend and configure trusted forwarding for Floodgate recognition. Unknown or unavailable integrations fall back to ordinary authentication unless verified identity is required.

Automatic sign-in skips the local password only. An enrolled authenticator is still mandatory. Players without local accounts can use `/register` to create one for local security features. Changing online mode or Floodgate account linking can change UUIDs. Resolve name conflicts before switching.

## Authenticator

Use `/account totp <password>` and enter the private setup key in a compatible authenticator. Choose time-based SHA-1, six digits, 30 seconds. Finish with `/account confirm <code>` within five minutes. The setup key is displayed privately in chat and may remain in client logs. Wait for a fresh code after confirming. Use `/login <code>` when prompted for the second factor. Keep the server clock synchronized. An accepted time step cannot be reused. Remove a factor with `/account disable <password> <code>`.

## Email

| Key | Default | Behavior |
| --- | --- | --- |
| `email_enabled` | false | Enable linking and recovery only after the SMTP settings below are complete. |
| `smtp_host` | empty | DNS name matching the submission server's TLS certificate. |
| `smtp_port` | 465 | SMTP submission port, usually 465 for TLS or 587 for STARTTLS. |
| `smtp_security` | `TLS` | Either implicit `TLS` or mandatory `STARTTLS`. No plaintext fallback. |
| `smtp_from` | empty | Verified sender address, without a display name. |
| `smtp_username` | empty | SMTP account name. The server must support AUTH PLAIN or LOGIN over TLS. |
| `smtp_password_env` | `QLOGIN_SMTP_PASSWORD` | Environment variable name. Put the SMTP credential in the server process environment and restart the server. Never enter the credential here. |
| `email_code_seconds` | 300 | Code lifetime, from 30 to 1800 seconds. Disconnecting always invalidates the code. |
| `email_cooldown_seconds` | 60 | Minimum wait per account, IP and recipient before sending another code, minimum one second. |

Use `/account email <address> <password>`, then `/account verify <code>` on the same connection. To remove a binding use `/account unbind <password>`. Check settings using `/account status`.

To reset a forgotten password, run `/recover` before login. Stay connected and enter `/recover <code> <new> <confirm>`. The code is valid once, with up to five attempts. The login timeout still applies. Allow enough time for mail delivery. Sign in again after a reset. Email recovery cannot remove a second factor.

## Administration

Use `/qlogin` in game after signing in, or `qlogin` from the console. The old `loginmod` alias still works. Paper uses `qlogin.admin`, granted to operators by default. Mods require the server's highest command permission.

| Subcommand | Effect |
| --- | --- |
| `status` | Show authenticated and connected counts. |
| `doctor` | Read-only check of database access, key and active policy. Verify forwarding separately on the host. |
| `reload` | Reload settings and translations. |
| `info <player>` | Show account dates, UUID and whether factors exist. |
| `lock <player>` | Require a fresh login on all active connections of this account. |
| `reset <player>` | Console only. Start or confirm a five-minute local reset. The old password argument is refused. |
| `unregister <player>` | Delete the account and its factors, then disconnect the player. Back up first. |
| `clear2fa <player>` | Console only. Remove an authenticator after independently verifying the owner's identity. |
| `migrate preview <source>` | Console only, with all players disconnected. Count eligible, matching and rejected records. |
| `migrate apply <source>` | Console only. Back up the destination and import eligible records in one transaction. |

### Local password reset

Verify ownership first. Run `qlogin reset <player>` from the server console. In a separate private terminal as the server account run `java -cp <jar> epochcraft.cn.qlogin.PasswordReset <data-directory> <player>`. Enter the new password twice at the hidden prompts. Repeat the initial console command within five minutes. Active connections are disconnected, the existing authenticator remains enrolled. Protect the server directory and disable host/proxy command logging for player logins.

## Backups and migration

Stop the server and back up the complete QLogin directory before upgrading. Retain `qlogin.key` securely alongside a protected backup of the database. Email addresses and authenticator keys are encrypted with this file. Loss of the key can make them unrecoverable. Limit read access to the server account. Keep backups and exports out of public repositories. Never run two QLogin instances on the same directory.

Use exactly one existing database, `players.db`, `loginmod.db` or Paper's `qlogin.db`. New servers create `players.db`. Legacy hashes upgrade to PBKDF2-HMAC-SHA256 on successful password verification. Restore the entire backup to roll back.

For AuthMe, stop the original server and place a consistent SQLite backup at `import/authme.db`. The expected table is `authme`, with `username`, `password`, optional `realname` and a canonical `uuid`. Use source `authme` for explicit UUIDs. Use `authme-offline` only if missing UUIDs should be derived from the exact offline player names, including case. Check the source for second factors, bans, custom columns and UUID rules before importing. Retain original access controls until they have been migrated separately. AuthMe SHA-256 and BCrypt records are supported. BCrypt accepts standard 2a, 2b and 2y records with cost 04 through 14. For old passwords longer than 72 UTF-8 bytes, reset them at the source before migration. Successful verification upgrades the record to PBKDF2. Rows with detected authenticators are rejected. Existing mail bindings are never assumed verified.

For another provider use `import/accounts.csv`, UTF-8 without a BOM, with header `uuid,username,password_hash` and no quoting. Source `csv` requires explicit UUIDs. Supported records include the same BCrypt formats, AuthMe `$SHA$`, QLogin Paper salted SHA-256, combined-salt QLogin hashes and QLogin PBKDF2. Never put plaintext passwords in this file. Unsupported hashes and ambiguous identities abort the entire import. The preview reports unsupported password records in both `rejected` and `resetRequired`. Resolve them at the source before retrying. Matching existing accounts are kept. The row limit per file is 250,000.

Only a clean preview enables one apply attempt on the same source within ten minutes. Any rejection blocks the batch. The console lists counts and up to twelve rejected row references with reasons. Restrict access to console logs. The service rechecks the source digest, account mapping and destination. It backs up the database and any existing qlogin.key together under backups/ before writing in one transaction. Verify representative accounts, then securely remove the import copy.

Use standalone offline SQLite snapshots with no sidecars. For MySQL or MariaDB use a consistent administrator-reviewed CSV export only. Never remove a factor to create a CSV. Input is limited to 256 MiB, with up to 512 characters per CSV line. Resolve original access policies separately before enabling public access.
