# QLogin 1.2.0

## Player experience

- Registration, sign-in and authenticator prompts use titles and subtitles. A timed action bar shows the remaining seconds and changes color for the last ten seconds.
- Customize English and Simplified Chinese messages, or create a language file with just your overrides.
- Link a verified email address, recover a password and enroll a time-based authenticator.

## Authentication

- Enforce connection-level command restrictions while locked, including operator commands. The first factor alone cannot unlock an account with two-step verification.
- Keep sign-in state scoped to the live connection. Publish login events on the host tick after verification succeeds.
- Queue database and password work away from gameplay. Keep SMTP delivery on a separate bounded worker. Storage errors keep the affected connection locked.
- Store new passwords with PBKDF2-HMAC-SHA256 and a random salt. Upgrade supported old records on verification. Encrypt authenticator keys and email addresses with a local key.
- Track failures for both source IP and player identity across reconnects. Reject reuse of an accepted authenticator time step.

## Server owners and developers

- Manage accounts with `/qlogin`. Preview and apply AuthMe (SHA-256 and BCrypt) or compatible CSV imports from the server console with a destination backup and transactional writes.
- Opt in to verified online-mode Java or Floodgate sign-in. Standalone Geyser recognition does not grant automatic authentication.
- Integrate using `QLoginApi`, `LoginEvent` or the synchronous Bukkit event. All QLogin runtime classes now use the `epochcraft.cn.qlogin` namespace.
- Share one Java authentication core between the four mod loaders and Paper. Keep existing database paths and import old Paper configuration values on first upgrade.

## Upgrade

Back up the entire data directory before installing. Use only the JAR for your host. Read the [configuration guide](core/src/main/resources/qlogin/CONFIG.md) for migration formats, security options and recovery instructions. Version 1.2.0 covers Minecraft 1.12.2 through 26.4.1. Older Forge builds remain in the previous release.
