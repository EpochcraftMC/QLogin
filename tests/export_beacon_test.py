"""Run the actual BeaconAuth exporter against disposable SQLite and world data."""
import csv
import json
from pathlib import Path
import sqlite3
import subprocess
import sys
import tempfile
import unittest

TOOL = Path(__file__).resolve().parents[1] / 'tools/export_beacon.py'
SUBJECT = 'ca367a97-514d-4e35-823f-809c89ac938b'
PLAYER = '36532b5e-c442-3dbb-a24c-c7e55d0f979a'  # Java OfflinePlayer:Alex
# A syntactically valid placeholder only. Java tests generate real verifiers separately.
HASH = '$argon2id$v=19$m=19456,t=2,p=1$' + 'A'*22 + '$' + 'A'*43


class ExportTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        base = Path(temp.name)
        self.db = base/'service.db'
        self.world = base/'beaconauth-identities.json'
        self.out = base/'beaconauth.csv'
        self.mapping = dict(version=1, identities={SUBJECT: PLAYER}, owners={PLAYER: SUBJECT},
                            mojangProfiles={}, mojangToSubject={})
        self.world.write_text(json.dumps(self.mapping))
        self.execute("""
            CREATE TABLE users(id, username, username_lower, created_at, updated_at, email,
                avatar_source, github_avatar_url, google_avatar_url, microsoft_avatar_b64,
                microsoft_avatar_content_type, identity_mode, minecraft_textures_value, minecraft_textures_signature);
            CREATE TABLE identities(id,user_id,provider,provider_user_id,password_hash,created_at,updated_at);
            CREATE TABLE passkeys(id,user_id,credential_id,credential_data,name,last_used_at,created_at);
            INSERT INTO users(id,username,username_lower,identity_mode) VALUES('%s','Alex','alex','legacy');
            INSERT INTO identities VALUES('1','%s','password','alex','%s',1,1);
            """ % (SUBJECT, SUBJECT, HASH))

    def execute(self, sql):
        db = sqlite3.connect(self.db)
        try:
            db.executescript(sql)
        finally:
            db.close()

    def invoke(self, success=False):
        before = self.db.read_bytes(), self.world.read_bytes()
        p = subprocess.run([sys.executable, TOOL, self.db, self.world, self.out],
                           text=True, capture_output=True)
        self.assertEqual(success, p.returncode == 0, p.stderr)
        for marker in (HASH, PLAYER, SUBJECT, 'Alex', 'private-marker', 'Traceback'):
            self.assertNotIn(marker, p.stdout + p.stderr)
        self.assertEqual(before, (self.db.read_bytes(), self.world.read_bytes()))

    def test_export_and_no_overwrite(self):
        self.invoke(True)
        with self.out.open(newline='') as f:
            self.assertEqual(list(csv.reader(f)), [['uuid','username','login_key','password_hash'],
                                                  [PLAYER,'Alex','alex',HASH]])
        self.assertIn(',"' + HASH + '"', self.out.read_text())
        self.out.write_text('keep this export')
        self.invoke()
        self.assertEqual(self.out.read_text(), 'keep this export')

    def test_mapping_conflict_or_unknown_format(self):
        for changes in (dict(owners={PLAYER:'other'}), dict(identities={SUBJECT:SUBJECT}),
                        dict(version=2), dict(mojangProfiles={SUBJECT:{}}), dict(extra=12)):
            self.world.write_text(json.dumps({**self.mapping, **changes}))
            self.invoke()
            self.assertFalse(self.out.exists())
        self.world.write_text('{"version":1,' + json.dumps(self.mapping)[1:])
        self.invoke()
        self.assertFalse(self.out.exists())

    def test_linked_accounts_and_inconsistent_snapshots(self):
        original = self.db.read_bytes()
        for statement in ("UPDATE users SET username='ALEX'", "UPDATE users SET username_lower='other'",
                          "UPDATE identities SET provider_user_id='other'",
                          "UPDATE users SET email='private-marker'", "UPDATE users SET identity_mode='mojang'",
                          "UPDATE identities SET provider='github'", "INSERT INTO passkeys(id) VALUES('1')",
                          "INSERT INTO identities SELECT * FROM identities",
                          "UPDATE identities SET password_hash='private-marker'",
                          "ALTER TABLE users ADD COLUMN unknownFactor"):
            self.db.write_bytes(original)
            self.execute(statement)
            self.invoke()
            self.assertFalse(self.out.exists())
        self.db.write_bytes(original)
        Path(str(self.db) + '-wal').touch()
        self.invoke()
        self.assertFalse(self.out.exists())


if __name__ == '__main__':
    unittest.main()
