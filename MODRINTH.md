# QLogin 1.2.1 candidate packages

These are unreleased server builds. [Published versions](https://github.com/EpochcraftMC/QLogin/releases) have their own version-specific checksums. Keep public listings on the published feature set until release approval.

## Server owners

Extract one JAR. Match both the loader and game version for mods. The Paper JAR covers multiple server versions. Check the [support matrix](docs/support-matrix.csv) and compare the exact file's SHA-256 before installation. See the [upgrade and rollback procedure](docs/upgrade-1.2.1.md) or [中文升级说明](docs/zh-CN/upgrade-1.2.1.md).

## Maintainers

The distribution contains 179 distinct mod files and one Paper plugin. The upload CSV maps each JAR to a loader, Minecraft target, suggested version identifier and checksum. It is a manifest for a publishing tool. The ZIP itself is a collection of server packages.

- Review [verification](docs/verification.md), [known limitations](docs/acceptance.md) and [migration coverage](docs/migration-sources.md) before preparing release notes.
- Mark files as server-side. Match each mod file to one game version and loader. Keep the cross-version Paper file in the plugin category. A mod-only CurseForge project accepts only the mod set.
- Keep API credentials outside build directories, CSV files, tickets, logs and packages. Only publish the verified files after approval.
