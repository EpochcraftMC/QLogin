# Command design for a future release

[Issue #9](https://github.com/EpochcraftMC/QLogin/issues/9) · [Current player commands](players.md) · [Current administrator commands](administration.md)

This is an interaction proposal. The 1.2.1 candidate retains its existing player commands. No alias is deprecated. The grouped forms below need separate implementation and testing before a later release.

## Three common cases

1. **Joining for the first time.** Check the server address. Use `/register <new-password> <repeat>` or `/reg` with the same two arguments. Wait for confirmation before playing. Choose a password unique to that server.
2. **Returning.** Use `/login <password>`, `/l` or `/log`. If prompted, enter the current authenticator code using `/login <code>`. Signing in with a verified identity can replace the password step only when the server allows it. The second step still applies.
3. **Forgotten password.** On a server with mail enabled and a verified address, request `/recover` and follow the private email instructions on the same connection. Use `/recover <code> <new-password> <repeat>` then sign in again. Without an eligible address, contact staff privately. Never post passwords, codes or screenshots in a ticket.

A server or proxy can record player commands. The administrator must review logging and provide a safe recovery channel. A player should stop and contact the owner privately if that channel is unavailable.

## Proposed player menu

| Current entry | Proposed display after sign-in | Access and compatibility |
| --- | --- | --- |
| `/login`, `/l`, `/log`, `/register`, `/reg`, `/recover` | Keep these top-level entries | Only these labels are accepted while locked, including while awaiting TOTP. The current authentication step determines what a command can do. |
| `/account status` | `/account status` | Only the caller's factor state. No address or secret. |
| `/changepassword`, `/changepw`, `/cpw` | `/account password` | Require current password and validate the new one. Lock other connections. |
| `/account totp`, `/account confirm`, `/account disable` | `/account totp setup / confirm / disable` | Show enrollment only if enabled. Require a password for setup and both password and code for removal. |
| `/account email`, `/account verify`, `/account unbind` | `/account email bind / verify / unbind` | Require a password to begin binding or remove it. Confirm only on the originating connection. |
| `/logout` | `/account logout` | Relock immediately, clear pending factors and detach the rider. |

Use one parser with an exact label table and a single permission check per action. Resolve existing aliases to the same handler without sending a second command to the server. Reject ambiguous syntax. Never reduce namespaced input to a bare label while locked. In a name collision, show an operator configuration warning without player input. The future menu should list only actions usable by the current connection.

## Administration

The root remains `/qlogin` with `/loginmod` as an alias. The labels in this table are current. Group them under headings in help without adding mandatory command depth. In the server console omit the initial slash.

| Help group | Commands | Caller |
| --- | --- | --- |
| Server | `status`, `doctor`, `reload` | Server console or signed-in administrator |
| Account | `info <player>`, `lock <player>`, `unregister <player>` | Server console or signed-in administrator. Deletion requires independent ownership checks and a backup. |
| Recovery | `reset <player>`, `resetpassword <player>`, `clear2fa <player>` | Server console only. Use the [private helper](administration.md#private-password-reset) for reset. Never restore the extra password argument. |
| Migration | `migrate preview <source>`, `migrate apply <source>` | Server console with all players offline. Require a fresh clean preview for apply. |

Paper requires `qlogin.admin` for in-game administration. Mods use the existing host operator permission. Neither permission counts as signing in. A signed-in administrator never inherits console-only capabilities. Do not add a top-level doctor command. Treat status and doctor as read-only and keep inputs out of error messages.

## Compatibility and acceptance

- Start a compatibility period only after every platform ships the replacement. Keep working aliases for at least two stable minor releases and six months, whichever is longer. Announce any future retirement in release notes first. Show a generic, rate-limited hint after successful use. Never repeat arguments or warn before authentication. Unsafe reset syntax remains refused throughout.
- Test the shared core and each of Fabric, Quilt, legacy and modern Forge, NeoForge, Spigot, Paper and Leaf. For each action above compare the old and proposed spelling, return value, side effect and required factors. Repeat as a new player, returning player, pending TOTP, signed-in user, locked operator, signed-in operator and console.
- Test name collisions, namespaced and mixed-case inputs, help and completion before login and after logout. Suggest only authorized literal subcommands. Never suggest account names, addresses, passwords, codes, seeds or data files. Keep completion empty when the host cannot filter it.
- Monitor host, proxy and observer logs with disposable values. Verify canceled commands stay canceled, QLogin handles each request once, and player messages reveal no other account. Repeat changes to credentials, removal of factors, migration rejection, lock and disconnect with overlapping connections. No new grouped form is accepted until all hosts pass.
