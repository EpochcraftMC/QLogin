# Optional integrations

[Guides](README.md) · [Administration](administration.md) · [中文](zh-CN/README.md)

Start on a private test server. Email and both automatic sign-in options are disabled by default. Change one option at a time and verify it with a new connection.

## Java online mode and Bedrock players

| Setting | When enabled |
| --- | --- |
| `premium_auto_login` | Use a Java identity verified by a server in online mode for the first factor. |
| `floodgate_auto_login` | Use an identity confirmed by the local Floodgate API for the first factor. |
| `require_verified_identity` | Deny entry without verified Java or Floodgate identity, including users who know a local password. |
| `totp_enrollment` | Allow new authenticator enrollment. Existing second factors remain enforced even when enrollment is disabled. |

1. Keep the identity switches off until the server handshake and forwarding setup are trusted. Changing online mode or Floodgate account linking can change UUIDs. Verify account ownership and name conflicts before a switch.
2. For Java automatic sign-in, use an authenticating server with `online-mode=true` and verified profile UUIDs. An offline backend cannot establish a verified identity from a forwarded name alone.
3. For Bedrock players, install a compatible Geyser setup. They can use the normal [player commands](players.md). To enable automatic sign-in, install Floodgate on the backend, set up trusted forwarding and verify that the local Floodgate API recognizes the player.
4. Merge the chosen options into `loginmod.json`. This example opts in only to verified Floodgate identities for automatic sign-in and keeps password sign-in available for everyone else.

   ```json
   {
     "premium_auto_login": false,
     "floodgate_auto_login": true,
     "require_verified_identity": false
   }
   ```

5. Run `qlogin reload` and reconnect. Check a verified player, an ordinary connection and an account with an authenticator. Geyser detection alone should leave the normal prompt in place. A verified identity still requires an enrolled second factor.

Enable `require_verified_identity` only if all intended users can meet that policy. Retain console access in case you need to turn it off.

### Check a Bedrock connection before rollout

Use a private test world with a disposable account. Record the Bedrock client version, server build, Geyser and Floodgate versions, forwarding mode, QLogin JAR hash and operator status. Keep credentials and player identifiers out of the report.

1. With both automatic sign-in options off, join from a Bedrock client. Before sign-in try a minecart, a boat, a horse, a block change and an unrelated command. Check the passenger list, player position, inventory and block on the server.
2. Sign in fully and confirm normal use. Sign out while riding and check that the rider detaches. Sign in again, disconnect while mounted, then reconnect. Verify that the previous session grants no access.
3. Repeat with an operator who has an enrolled authenticator. After the password step, confirm the same restrictions. After a valid code, confirm the same permitted actions.
4. Enable only the intended identity provider and rejoin. Verify that its recognized profile skips only the password and still needs an enrolled second factor. Compare with an ordinary, unverified connection. Repeat for each proxy route.

Record each step as passed, failed or untested. The [release server table](server-checks.csv) identifies the Java clients used with Geyser loaded. A separate Bedrock result requires a Bedrock client.

## Email binding and recovery

Use a distinct SMTP account with a verified sender address. Confirm the provider supports authenticated submission using TLS with PLAIN or LOGIN authentication. The following values are placeholders. Replace them with your provider's actual settings.

```json
{
  "email_enabled": true,
  "smtp_host": "smtp.example.org",
  "smtp_port": 465,
  "smtp_security": "TLS",
  "smtp_from": "noreply@example.org",
  "smtp_username": "noreply@example.org",
  "smtp_password_env": "QLOGIN_SMTP_PASSWORD",
  "email_code_seconds": 300,
  "email_cooldown_seconds": 60,
  "login_timeout_seconds": 180
}
```

1. Use your hosting panel or service manager to set the environment variable `QLOGIN_SMTP_PASSWORD` for the server process. Put only its **name** in the JSON file. Keep its value out of commands, screenshots and source control.
2. For implicit TLS, use the provider's TLS port, often 465. For mandatory STARTTLS, use `"smtp_security": "STARTTLS"` and the provider's submission port, often 587. Use a host name covered by the certificate.
3. Restart the server so it receives the environment variable. Check the log. A configuration reload alone cannot change an existing process environment.
4. Follow [email binding](players.md#link-an-email-and-recover-a-password) with a test address. Confirm the account status, sign out, then request recovery and reset the test password.
5. Check that the player must sign in again and that the previous recovery code no longer works. Preserve `qlogin.key` and include it in protected backups.

A code is tied to its connection. Whichever expires first, the code or login deadline, controls how much time a player has. The cooldown applies to the account, IP and recipient. See [troubleshooting](troubleshooting.md) for missing mail.

## One-time timeout recovery

The default policy is `reconnect_grace_minutes = 0` and `reconnect_trusted_direct = false`. Leave it off on proxy backends, tunnels, shared bridge addresses or servers where the physical client address and identity cannot be established. Ordinary offline accounts remain password protected. Geyser detection alone never grants recovery.

For a controlled trial on a verified direct host, merge these fields into `loginmod.json` and run `qlogin reload`. This example deliberately disables independent auto-login policies so you can observe the result.

```json
{
  "reconnect_grace_minutes": 1,
  "reconnect_trusted_direct": true,
  "premium_auto_login": false,
  "floodgate_auto_login": false
}
```

1. Confirm the settings with `qlogin doctor`. Only an integer from 0 through 5 is accepted. The diagnostic displays policy, not a guarantee of host support.
2. Sign in with a local password or finish registration on a direct, verified Java online-mode or Floodgate connection. Complete any authenticator prompt. A normal disconnect, quit or logout never creates recovery state.
3. On a host-confirmed read timeout, QLogin keeps one short-lived entry in memory. Before the deadline, a new connection has to match the verified source, UUID, exact name and socket address. Floodgate also needs unchanged linked-account, Java UUID and XUID details and no proxy flag. An unknown or local loopback peer is ineligible. A mismatching attempt for that UUID consumes the opportunity.
4. A fresh TOTP is still required when enabled. Both deadlines apply. Recovery never extends the window. A second disconnect requires normal sign-in. Login via a separate auto-login policy can still occur if you explicitly enable it.
5. Clear all pending entries by disabling either option and reloading. Account lock, administrative reset, account removal and factor or password changes invalidate eligibility. Reload, process restart and overlapping sessions prevent reuse. Once revoked, a connection cannot issue a new grant even if you sign in again on it. Join on a new connection and complete all factors to become eligible again.

Paper needs an explicit `TIMED_OUT` quit reason and matching real and presented addresses. Modern mods check the actual channel and a Netty read timeout. Spigot without the quit reason, legacy Forge through 1.16.5, ambiguous routes, and mismatched hosts use normal sign-in. Confirm both positive and negative cases in your own trusted environment before opening access. See [validation limits](acceptance.md).
