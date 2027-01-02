# Development checks for issues #2–#9

[Plan #10](https://github.com/EpochcraftMC/QLogin/issues/10) · [1.2.0 baseline](verification.md) · [Private reporting](../SECURITY.md)

These checks describe a development branch. The release matrix, release notes and downloads still refer to the published 1.2.0.

## Baseline and decision rules (#8)

Start from tag `1.2.0` at `3a2fe6945fda7e31913cde5dfbdde9078152a2b0`. A local rerun on Windows with Temurin 25.0.4 passed 34 core tests, the shaded Paper smoke check and 53 Spigot API checks (75 members each). Spigot 1.16 has no separate API file.

1. Exercise the current connection with a new player, a known player, an operator, a pending second factor, a complete login, logout and reconnect. Check the world state as well as the event result. Keep a separate record for each server fork, client and identity provider.
2. Check command aliases, log redaction, original configuration, language files and disposable migration sources. Test with the server stopped for backups. Restore the database, sidecars, matching key, configuration and original JAR together. Never test against a production account directory.
3. Rebuild all targets. Separate live world checks from JVM, loader, signature and API checks. Record untested combinations. Hash the tested files before staging. Reject missing, changed or additional artifacts.
4. Record independent results and limits for each issue. Only merged, verified changes belong in a released changelog. A successful build does not authorize publication.
