# Migrate accounts safely

[Guides](README.md) · [Back up or roll back](installation.md#roll-back) · [中文](zh-CN/README.md)

For an existing QLogin installation, follow [the upgrade instructions](installation.md#upgrade-from-qlogin-11). The importer below is for another login provider.

## Prepare a private migration

1. Stop the source server. Save a consistent copy of the source data and the entire destination directory. Work on a private test server first.
2. Check how the old and new servers assign UUIDs. Preserve player name case. Identify bans, two-factor requirements, mail policies and custom columns that must be handled separately.
3. Put a **copy** of one source file in the `import/` directory under [the active QLogin data directory](administration.md#locate-the-active-files). Keep the original unchanged.
4. Start QLogin with public access closed and every player disconnected. Run migration commands from the server console.

## Select the source

| Source | File | Identity rule |
| --- | --- | --- |
| `authme` | `import/authme.db` | AuthMe SQLite with a canonical UUID on every row. |
| `authme-offline` | `import/authme.db` | Keep explicit UUIDs. For missing ones, derive offline UUIDs from exact player names. |
| `csv` | `import/accounts.csv` | Explicit UUID for every row. |

AuthMe needs the `authme` table with `username` and `password`. A nonempty `realname` takes precedence over `username`. Use the offline option only when the old and new servers use the same case-sensitive offline names. Incorrect identity mapping can separate players from their accounts.

For another provider, export unquoted UTF-8 CSV without a byte order mark. The first line must be exactly

```text
uuid,username,password_hash
```

Use one account per subsequent line. Export only supported stored hashes. Never include a plaintext password. The supported formats are AuthMe `$SHA$`, BCrypt 2a/2b/2y with cost 04–14, legacy QLogin combined salt, QLogin Paper salted SHA-256 and QLogin PBKDF2. Existing BCrypt passwords longer than 72 UTF-8 bytes need a reset on the source system. The limit is 250,000 rows per file.

## Preview and apply

For an AuthMe database with UUIDs, first run

```text
qlogin migrate preview authme
```

An example preview for 120 rows is `Preview eligible=117 existing=3 rejected=0 resetRequired=0`.

| Field | What to check |
| --- | --- |
| `eligible` | Number of new accounts to insert. |
| `existing` | The same UUID and name already match. QLogin preserves the destination record. |
| `rejected` | Resolve invalid identities, name conflicts, duplicates, detected authenticators and unsupported hashes before applying. |
| `resetRequired` | Subset of rejected rows whose password format is unsupported. Reset at the source or produce a compatible export. |

A rejected row stops the whole import. Keep prior access controls until you have migrated them separately. Imported addresses are never treated as verified mailboxes. If the preview is clean and the counts match your source, run

```text
qlogin migrate apply authme
```

For other sources, change `authme` in both commands to `authme-offline` or `csv`. The apply operation rereads the file, creates a destination backup in `backups/` and writes the eligible accounts in a transaction.

## Check the result

- Confirm the imported count and backup filename. Run `qlogin info <player>` on a known test account.
- Sign in with an existing test password, reconnect and try again. A successful legacy password check updates the stored format.
- Confirm that expected name and UUID mappings survived. Establish any required additional factors before restoring public access.
- Securely remove the temporary import copy after validation. If anything is inconsistent, stop the server and [restore the complete backup](installation.md#roll-back).
