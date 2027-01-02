"""Reduce an authorized BeaconAuth SQLite snapshot and its world mapping to password-only offline accounts."""
import argparse
import csv
import json
import os
from pathlib import Path
import re
import sqlite3
import sys
import uuid


def require(ok):
    if not ok:
        raise ValueError('Unsupported snapshot')


def unique(pairs):
    result = dict(pairs)
    require(len(result) == len(pairs))
    return result


def offline_id(name):
    # Java's UUID.nameUUIDFromBytes uses a version-3 UUID with no namespace prefix.
    import hashlib
    raw = hashlib.md5(('OfflinePlayer:' + name).encode('ascii'), usedforsecurity=False).digest()
    return str(uuid.UUID(bytes=raw, version=3))


def collect(snapshot, mapping):
    require(not snapshot.is_symlink() and not mapping.is_symlink())
    require(snapshot.is_file() and snapshot.stat().st_size <= 256 * 1024 * 1024)
    require(mapping.is_file() and mapping.stat().st_size <= 64 * 1024 * 1024)
    for suffix in ('-wal','-shm','-journal'):
        require(not os.path.lexists(str(snapshot) + suffix))
    world = json.loads(mapping.read_text(encoding='utf-8'), object_pairs_hook=unique)
    require(set(world) == {'version','identities','owners','mojangProfiles','mojangToSubject'})
    require(type(world['version']) is int and world['version'] == 1)
    require(world['mojangProfiles'] == {} and world['mojangToSubject'] == {})
    owners, identities = world['owners'], world['identities']
    require(type(owners) is dict and type(identities) is dict)
    require(0 < len(identities) == len(owners) <= 250000)
    columns = {
        'users': 'id username username_lower created_at updated_at email avatar_source github_avatar_url '
                 'google_avatar_url microsoft_avatar_b64 microsoft_avatar_content_type identity_mode '
                 'minecraft_textures_value minecraft_textures_signature',
        'identities': 'id user_id provider provider_user_id password_hash created_at updated_at',
        'passkeys': 'id user_id credential_id credential_data name last_used_at created_at'
    }
    db = sqlite3.connect(snapshot.resolve().as_uri() + '?mode=ro&immutable=1', uri=True)
    try:
        db.execute('PRAGMA trusted_schema=OFF')
        db.execute('PRAGMA query_only=ON')
        db.execute('PRAGMA temp_store=MEMORY')
        for table, fields in columns.items():
            require(db.execute("SELECT 1 FROM sqlite_schema WHERE type='table' AND name=? AND sql LIKE 'CREATE TABLE %'",
                               (table,)).fetchone())
            info = db.execute('PRAGMA table_xinfo(' + table + ')').fetchall()
            require(all(not row[6] for row in info) and {row[1] for row in info} == set(fields.split()))
        require(not db.execute('SELECT 1 FROM passkeys LIMIT 1').fetchone())
        require(db.execute('SELECT count(*) FROM identities').fetchone()[0] == len(identities))
        require(db.execute('SELECT count(*) FROM users').fetchone()[0] == len(identities))
        result = []
        seen = set()
        names = set()
        for subject, name, lower, key, verifier, eligible in db.execute("""
                SELECT u.id, u.username, u.username_lower, i.provider_user_id, i.password_hash,
                       i.provider='password' COLLATE BINARY AND u.email IS NULL
                       AND (u.identity_mode IS NULL OR u.identity_mode='legacy' COLLATE BINARY)
                       AND u.minecraft_textures_value IS NULL AND u.minecraft_textures_signature IS NULL
                       AND u.avatar_source IS NULL AND u.github_avatar_url IS NULL AND u.google_avatar_url IS NULL
                       AND u.microsoft_avatar_b64 IS NULL AND u.microsoft_avatar_content_type IS NULL
                FROM users u LEFT JOIN identities i ON i.user_id=u.id COLLATE BINARY ORDER BY u.id"""):
            require(eligible and subject not in seen and subject in identities and str(uuid.UUID(subject)) == subject)
            require(re.fullmatch('[A-Za-z0-9_]{1,16}', name) and name.lower() == lower == key and lower not in names)
            owner = identities[subject]
            require(owner == offline_id(name) and owners.get(owner) == subject)
            require(re.fullmatch(r'[$]argon2id[$]v=19[$]m=19456,t=2,p=1[$][A-Za-z0-9+/]{22}[$][A-Za-z0-9+/]{43}',verifier))
            seen.add(subject)
            names.add(lower)
            result.append((owner, name, key, verifier))
        require(len(seen) == len(identities))
        return result
    finally:
        db.close()


def export(snapshot, mapping, output):
    rows = collect(snapshot, mapping)
    # Keep the output in an operator-owned directory. Never overwrite an earlier export.
    fd = os.open(output, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    try:
        with os.fdopen(fd, 'w', encoding='ascii', newline='') as stream:
            writer = csv.writer(stream, lineterminator='\n')
            writer.writerow(['uuid', 'username', 'login_key', 'password_hash'])
            writer.writerows(rows)
    except BaseException:
        output.unlink(missing_ok=True)
        raise
    return len(rows)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('snapshot', type=Path)
    parser.add_argument('mapping', type=Path)
    parser.add_argument('output', type=Path)
    args = parser.parse_args()
    try:
        print('Exported offline accounts:', export(args.snapshot, args.mapping, args.output))
    except Exception:
        sys.exit('No complete export. Check snapshot format, world ownership, linked identities and output permissions.')
