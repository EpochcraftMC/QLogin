# Troubleshooting

[Guides](README.md) · [Configuration](../core/src/main/resources/qlogin/CONFIG.md) · [中文](zh-CN/README.md)

Keep the server private while investigating account or access problems. Start with `qlogin status` and [`qlogin doctor`](administration.md#diagnostics) in the console and read the first QLogin startup error. Redact personal data before sharing any output.

## The server cannot load the JAR

- Verify the exact game version, loader, server Java runtime and filename against the [support table](support-matrix.csv). Keep one active QLogin JAR.
- Check that the mod is in `mods/` or the Paper plugin is in `plugins/`. A distribution archive, core library or sources JAR cannot start QLogin on its own.
- For legacy Fabric or Quilt, check whether the target requires Legacy Fabric Intermediary or Ornithe Calamus mappings.
- For an initialization error, inspect JSON syntax, directory access and the active database filename. Restore the matching backup if a database or key was lost.

## Players stay locked or see the wrong account

1. Use `qlogin info <player>` to check for a unique record. Compare the expected UUID privately, especially after changing online mode, a proxy or Floodgate account linking.
2. Check the prompt. After a password, `/login <code>` can still be required. Wait for a new code if the current time step has already been accepted.
3. Check the timeout and cooldown. A temporary limit is shared by the same account or IP across reconnects. Confirm the proxy passes the intended remote address.
4. If verified identity is required, check the Java handshake or local Floodgate API. Restore the last working policy from the console if legitimate users cannot connect.

Never discard an existing account to work around an identity conflict. Resolve ownership and restore the correct UUID mapping first.

## The title or translation did not change

Edit `loginmod.json` in the active directory. Use `show_title`, `show_action_bar` and `show_countdown_bar` to enable each part of the display. A disabled deadline shows a waiting message. Check the language filename, UTF-8 encoding, JSON syntax and format arguments. Run `qlogin reload` and reconnect. If the reload failed, the previous settings remain active.

## Recovery mail never arrives

Check that the test account completed `/account email verify <code>`. A recovery request can return the same message for an unlinked address. Check the spam folder, verified sender, SMTP host, TLS mode, certificate and server process environment. Restart after changing the environment variable. Wait for the cooldown and keep the player connected while testing. See [email setup](integrations.md#email-binding-and-recovery).

## A database or key error appears

Stop the server and preserve its current directory before making changes. Select one active database and keep all backup copies outside the active path. Restore the original `qlogin.key` with the matching database if encrypted information exists. Generating a different key will leave the original values unreadable. Keep protected actions locked until startup and login succeed.

## A migration reports rejected records

Review the [preview fields](migration.md#preview-and-apply). Check duplicate names, UUIDs, unsupported hashes and existing second factors. Correct the source copy, repeat the preview and ensure the counts agree. Do not remove second-factor data merely to make the import pass.

## Report a reproducible problem

Use [private reporting](../SECURITY.md) for security issues. For ordinary bugs, use the [bug report form](https://github.com/EpochcraftMC/QLogin/issues/new?template=bug_report.yml). Include the exact JAR filename, Minecraft and Java versions, loader or server build, reproduction steps with a test account, and the shortest relevant redacted error. Keep passwords, tokens, codes, email addresses, player identifiers, IP addresses, database files and keys private.

## A returning player still needs a password

This is expected by default. Confirm both [timeout options](integrations.md#one-time-timeout-recovery), a host-confirmed abnormal timeout, direct verified identity, unchanged socket address, unexpired deadline and completion of every factor. A regular quit or an already recovered connection does not qualify. Keep normal login enabled. Do not work around an unknown network route by trusting a player name or shared IP.
