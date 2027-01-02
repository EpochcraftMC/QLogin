# Migrate accounts safely

[Guides](README.md) · [Back up or roll back](installation.md#roll-back) · [中文](zh-CN/README.md)

See the [13-source compatibility review](migration-sources.md) before preparing a copy.

For an existing QLogin installation, follow the upgrade instructions for [1.2.1](upgrade-1.2.2.md), [1.2.0](upgrade-1.2.1.md) or [1.1](installation.md#upgrade-from-qlogin-11). The importer below is for another login provider.

## Prepare a private migration

1. Stop the source server. Save a consistent copy of the source data and the entire destination directory. Work on a private test server first.
2. Check how the old and new servers assign UUIDs. Preserve player name case. Identify bans, two-factor requirements, mail policies and custom columns that must be handled separately.
3. Put a **copy** of the selected source and any required name map in the `import/` directory under [the active QLogin data directory](administration.md#locate-the-active-files). Keep the original unchanged.
4. Start QLogin with public access closed and every player disconnected. Run migration commands from the server console. Restrict the data, console and log directories to the service account.
5. For MySQL, MariaDB or another remote store, have its administrator produce a consistent offline export. Only a reviewed three-column CSV is accepted for these sources. A SQL dump, a live database, and a renamed MySQL data file cannot be used as AuthMe SQLite input. CSV carries no second factors, bans or permissions. Resolve them separately before converting anything. Keep the original restrictions until verified on the destination.

## Select the source

| Source | File | Identity rule |
| --- | --- | --- |
| `authme` | `import/authme.db` | AuthMe SQLite with a canonical UUID on every row. |
| `authme-offline` | `import/authme.db` | Keep explicit UUIDs. For missing ones, derive offline UUIDs from exact player names. |
| `csv` | `import/accounts.csv` | Explicit UUID for every row. |

AuthMe needs the `authme` table with `username` and `password`. A nonempty `realname` takes precedence and must agree with `username` apart from case. Supply a closed, standalone SQLite copy without WAL, SHM or rollback journals. If sidecars exist, take a fresh consistent snapshot. Never discard sidecars to make a copy pass. AuthMe accepts only the supported AuthMe SHA and BCrypt encodings. Additional premium UUIDs, online UUIDs, Floodgate UUIDs or XUIDs require manual review. Never guess a linked identity. Use the offline option only when the old and new servers use the same case-sensitive offline names. Incorrect identity mapping can separate players from their accounts.

For another provider, export unquoted UTF-8 CSV without a byte order mark. The first line must be exactly

```text
uuid,username,password_hash
```

Use one account per subsequent line. Export only supported stored hashes. Never include a plaintext password. The supported formats are AuthMe `$SHA$`, BCrypt 2a/2b/2y with cost 04–14, legacy QLogin combined salt, QLogin Paper salted SHA-256 and QLogin PBKDF2. Existing BCrypt passwords longer than 72 UTF-8 bytes need a reset on the source system. Each file is limited to 250,000 accounts and 256 MiB. CSV rows must fit in 512 characters including any carriage return.

### Additional SQLite layouts

Check the exact [reviewed revisions and password profiles](migration-sources.md). Provide only a consistent, stopped SQLite copy. The new readers refuse missing or unknown columns. An additional identity, recovery state or required factor may block an entire batch.

| Source | Files under `import/` | Identity checks |
| --- | --- | --- |
| `openlogin-offline` | `openlogin.db` | Lowercase key and exact real name for a standard offline UUID |
| `simpleauth-offline` | `simpleauth.db`, `simpleauth-names.csv` | Confirm the original name and offline UUID, including placeholder rows |
| `directauth-offline` | `directauth.db`, `directauth-names.csv` | Schema 2, confirm lowercase key and any stored player or offline UUID |
| `librelogin` | `librelogin.db` | Explicit backend UUID and split verifier fields |
| `libreloginnext` | `libreloginnext.db` | Explicit UUID, full verifier, no additional identity or recovery state |
| `authcore` | `authcore.db` | Offline mode, no lock, device trust or extra factors |
| `easyauth` | `easyauth.db` | Version 1 offline JSON with no pending restrictions or passkeys |
| `loongauth` | `loongauth.db` | Schema 2, matching lowercase key and no pending reset |

For a name map, provide UTF-8 without BOM with header `uuid,username`. Use one unquoted row per source account, including the full canonical offline UUID and **original** spelling from the authoritative backend. Do not guess case from a login key. Extra rows, collisions and missing mappings prevent import. Both files are rechecked on apply.

### Offline exports

Work in a new, private, empty directory. Keep the originals closed. Treat the resulting CSV as sensitively as the database. No online accounts, linked accounts or alternate sign-in methods should be silently discarded.

- **MixAuth 1.4.0** uses H2. Open a trusted offline snapshot with matching H2 2.4.240 tooling in read-only mode (`ACCESS_MODE_DATA=r` and `IFEXISTS=TRUE`). Run [export-mixauth.sql](../tools/export-mixauth.sql) in that session. H2 writes `mixauth.csv` in its working directory. Use an empty directory to avoid overwriting an earlier export. Copy it to `import/mixauth.csv`. Preview with `qlogin migrate preview mixauth-export`. The H2-quoted six-column layout preserves lock and alias flags. Resolve every flagged row before applying.
- **BeaconAuth** requires the service’s stopped SQLite copy and the corresponding `beaconauth-identities.json` from the world. Use Python 3.10+ with a current SQLite library. Run `python tools/export_beacon.py service.db beaconauth-identities.json beaconauth.csv`. The [exporter](../tools/export_beacon.py) checks both directions of the version 1 mapping. A mismatched or renamed identity, additional factor, email, OAuth, Mojang association or existing output blocks export. Copy the result to `import/beaconauth.csv` and preview with `qlogin migrate preview beaconauth-export`. Keep the quotes around the last field.

Leave these CSV files in the exporter's format. Do not edit them in a spreadsheet. Confirm row counts, identity policy, external permissions and restrictions before using the matching `apply` command.

## Preview and apply

For an AuthMe database with UUIDs, first run

```text
qlogin migrate preview authme
```

An excerpt for 120 rows might read `Preview eligible=117 existing=3 rejected=0 resetRequired=0`.

| Field | What to check |
| --- | --- |
| `eligible` | Number of new accounts to insert. |
| `existing` | The same UUID and name already match. QLogin preserves the destination record. |
| `rejected` | Resolve invalid identities, name conflicts, duplicates, detected authenticators and unsupported hashes before applying. |
| `resetRequired` | Subset of rejected rows whose password format is unsupported. Reset at the source or produce a compatible export. |
| `uuidConflict` / `nameConflict` | UUID belongs to a different name, or the name belongs to another UUID. |
| `caseDifference` / `duplicate` | Check the spelling on both servers and every duplicate in the source. |
| `unknownHash` / `old2FA` | Review the unsupported password format or an existing second factor. |
| `manual` | Correct a malformed record or an ambiguous identity at the source. |

A row can have multiple reasons. Each rejected row counts once toward `rejected`. The console shows at most 12 entries. Use `lineN` for physical CSV lines (header is line 1) or `rowidN` for SQLite row IDs. `omitted` counts additional rejected rows. Only source references and reason codes are shown. QLogin writes no report file. The host can retain console output under its own log policy. Restrict access and set a short retention period.

A rejected row stops the whole import. Keep prior access controls until you have migrated them separately. Imported addresses are never treated as verified mailboxes. If the preview is clean and the counts match your source, run

```text
qlogin migrate apply authme
```

For other sources, change `authme` in both commands to the exact source label above. The name map, where required, is also bound to the preview. A clean preview with eligible accounts is valid once, for ten minutes on that running server. A new preview replaces it. Any apply attempt consumes it. A join, reload, restart, changed source bytes, changed destination or different mode requires a new preview. Never edit a copy in use. QLogin rereads the source, checks its SHA-256 and compares the proposed records. It then checks the backup and writes eligible accounts in one transaction. Exact existing matches keep their old destination passwords and factors. A failed write rolls back the entire batch.

The automatic directory `backups/before-import-…/` contains the original database filename and the matching `qlogin.key` when present. A key that cannot open existing factors blocks the import. Keep your full stopped-server backup as well. The automatic snapshot omits configuration, history and permission files.

## Check the result

- Confirm the imported count and backup filename. Run `qlogin info <player>` on a known test account.
- Sign in with an existing test password, reconnect and try again. A successful legacy password check updates the stored format.
- Confirm that expected name and UUID mappings survived. Establish any required additional factors before restoring public access.
- Securely remove the temporary import copy after validation. If anything is inconsistent, stop the server and [restore the complete backup](installation.md#roll-back).
