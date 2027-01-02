# QLogin 1.2.2 command map

[Issue #9](https://github.com/EpochcraftMC/QLogin/issues/9) · [Current player commands](players.md) · [Current administrator commands](administration.md)

Use `/account` after sign-in to list the operations available for this account and connection. See the [player guide](players.md) for arguments and [administration](administration.md) for permissions. No extra admin command is required.

## Three common cases

1. **Joining for the first time.** Check the server address. Use `/register <new-password> <repeat>` or `/reg` with the same two arguments. Wait for confirmation before playing. Choose a password unique to that server.
2. **Returning.** Use `/login <password>`, `/l` or `/log`. If prompted, enter the current authenticator code using `/login <code>`. Signing in with a verified identity can replace the password step only when the server allows it. The second step still applies.
3. **Forgotten password.** On a server with mail enabled and a verified address, request `/recover` and follow the private email instructions on the same connection. Use `/recover <code> <new-password> <repeat>` then sign in again. Without an eligible address, contact staff privately. Never post passwords, codes or screenshots in a ticket.

A server or proxy can record player commands. The administrator must review logging and provide a safe recovery channel. A player should stop and contact the owner privately if that channel is unavailable.

## Signed-in player menu

| Compatible entry | Preferred entry after sign-in | Access and compatibility |
| --- | --- | --- |
| `/login`, `/l`, `/log`, `/register`, `/reg`, `/recover` | Keep these top-level entries | Only these labels are accepted while locked, including while awaiting TOTP. The current authentication step determines what a command can do. |
| `/account status` | `/account status` | Only the caller's factor state. No address or secret. |
| `/changepassword`, `/changepw`, `/cpw` | `/account password` | Require current password and validate the new one. Lock other connections. |
| `/account totp`, `/account confirm`, `/account disable` | `/account totp setup / confirm / disable` | Show enrollment only if enabled. Require a password for setup and both password and code for removal. |
| `/account email`, `/account verify`, `/account unbind` | `/account email bind / verify / unbind` | Require a password to begin binding or remove it. Confirm only on the originating connection. |
| `/logout` | `/account logout` | Relock immediately, clear pending factors and detach the rider. |

The server processes an alias once. Before authentication it accepts only exact unqualified authentication labels. Completion is restricted to literal command words. Actions requiring an active setup or mail challenge appear only while available. If a legacy password itself equals `setup`, `confirm` or `disable`, use `/account totp setup <password>` to make the intended action explicit. The grouped syntax avoids sending credentials to an incomplete subcommand.

## Administration

The root remains `/qlogin` with `/loginmod` as an alias. The groups below share the same top-level command. In the server console omit the initial slash.

| Help group | Commands | Caller |
| --- | --- | --- |
| Server | `status`, `doctor`, `reload` | Server console or signed-in administrator |
| Account | `info <player>`, `lock <player>`, `unregister <player>` | Server console or signed-in administrator. Deletion requires independent ownership checks and a backup. |
| Recovery | `reset <player>`, `resetpassword <player>`, `clear2fa <player>` | Server console only. Use the [private helper](administration.md#private-password-reset) for reset. Never restore the extra password argument. |
| Migration | `migrate preview <source>`, `migrate apply <source>` | Server console with all players offline. Require a fresh clean preview for apply. |

Paper requires `qlogin.admin` for in-game administration. Mods use the existing host operator permission. Neither permission counts as signing in. A signed-in administrator never inherits console-only capabilities. Do not add a top-level doctor command. Treat status and doctor as read-only and keep inputs out of error messages.

## Compatibility and acceptance

The 1.2.1 player commands and aliases are retained throughout 1.2.x. No removal date is set. A successful legacy password, email or authenticator operation can display one migration hint per connection. The former reset syntax with a password argument stays refused. Never add a secret to an administrator command.

The [checks](verification.md) distinguish core and packaged command tests from real clients. Test host-specific command collisions before deployment. Disable logging of player credentials at the host, proxy and other plugins. The [acceptance notes](acceptance.md) describe limits of event ordering and log control.
