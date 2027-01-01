# Player guide

[Guides](README.md) · [Server settings](administration.md) · [中文](zh-CN/README.md)

Enter commands in Minecraft chat. Replace each placeholder, including the angle brackets, with your own value. Use a unique password without spaces. Some clients, proxies and plugins keep command history. Never use your Microsoft account password.

## Register, sign in and sign out

| What you see | What to do |
| --- | --- |
| Create an account | Run `/register <password> <confirm>`. Type the same password twice. The default length is 8–64 characters. |
| Welcome back | Run `/login <password>`. |
| Two-step verification | Run `/login <code>` using a fresh six-digit authenticator code. |
| Signed in | Resume normal gameplay. |
| Leaving a shared computer | Use `/logout`, disconnect and close the client. |

The countdown covers all required steps. The last ten seconds appear in red. Signing out locks the connection again. Reconnecting always starts a new session. Server owners can enable automatic identity verification.

`/reg` is short for `/register`. `/l` and `/log` are short for `/login`. Ordinary commands, including operator commands, stay locked until authentication finishes. The email recovery command is available while locked when the server enables recovery.

## Manage account security

- Check your settings with `/account status`.
- Change a password with `/changepassword <old> <new>`. Use a different new password.
- A player admitted via a verified Java or Floodgate identity can use `/register` to set a local password for these features if the account has none.

### Add an authenticator

1. Sign in, then run `/account totp <password>`.
2. Enter the private setup key in your authenticator. Choose time-based codes, SHA-1, six digits and a 30-second period. Keep the key out of chat screenshots, streams and shared logs.
3. Run `/account confirm <code>` within five minutes. Wait for the next code before testing a sign-in. Accepted time steps cannot be reused.
4. Sign out, enter your password and then use `/login <code>` when prompted. Keep your device clock synchronized.

To remove the factor, use `/account disable <password> <code>` after signing in. If the device is lost, contact the owner through the server's identity recovery process.

### Link an email and recover a password

1. Once email is enabled, sign in and run `/account email <address> <password>`.
2. Stay connected. Enter `/account verify <code>` using the code delivered to that mailbox.
3. Check `/account status`. To unlink the address, use `/account unbind <password>`.

If you forget the password, run `/recover` **before signing in**. On the same connection, use `/recover <code> <new> <confirm>`. Then sign in with the new password. An enrolled authenticator remains required.

The server's login deadline still applies while waiting for mail. A disconnect invalidates the code. Wait for the cooldown and request a new code if needed. [More help](troubleshooting.md).
