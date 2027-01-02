"""Exercise old, new and restored packaged JARs with disposable data only. Requires JDK 25."""
import argparse
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
from zipfile import ZipFile

from prepare import JAVA, JAVAC, ROOT, resolve


def sha(file):
    return hashlib.sha256(file.read_bytes()).hexdigest()


def check(previous, candidate):
    previous, candidate = previous.resolve(), candidate.resolve()
    for jar in (previous, candidate):
        with ZipFile(jar) as archive:
            if 'epochcraft/cn/qlogin/Gate.class' not in archive.namelist():
                raise ValueError('Expected an epochcraft.cn.qlogin server package')
    with tempfile.TemporaryDirectory() as tmp:
        temp = Path(tmp)
        data, backup, restored = (temp / name for name in ('active', 'backup', 'restored'))
        gson = resolve('deps/gson.jar')
        subprocess.run([JAVAC, '-encoding', 'UTF-8', '-proc:none', '--release', '8', '-Xlint:-options',
                        '-cp', os.pathsep.join(map(str, [candidate, gson])), '-d', temp,
                        ROOT / 'tests/UpgradeProbe.java', ROOT / 'tests/ArgonProbe.java'], check=True, cwd=temp)
        subprocess.run([JAVA, '-XX:ActiveProcessorCount=2', '-cp', os.pathsep.join(map(str, [temp, candidate, gson])),
                        'epochcraft.cn.qlogin.ArgonProbe'], cwd=temp, timeout=60, check=True)

        def phase(jar, directory, step):
            cp = os.pathsep.join(map(str, [temp, jar, gson]))
            subprocess.run([JAVA, '-XX:ActiveProcessorCount=2', '--enable-native-access=ALL-UNNAMED',
                            '-Djava.io.tmpdir=' + str(temp), '-cp', cp, 'epochcraft.cn.qlogin.UpgradeProbe',
                            directory, step], check=True, timeout=180, cwd=temp)

        phase(previous, data, 'baseline')
        shutil.copytree(data, backup)
        frozen = {p.relative_to(backup): sha(p) for p in backup.rglob('*') if p.is_file()}
        for name in ('players.db', 'qlogin.key', 'loginmod.json', 'lang/custom.json'):
            if Path(name) not in frozen:
                raise ValueError('Missing baseline fixture')
        phase(candidate, data, 'upgrade')
        for name in ('qlogin.key', 'loginmod.json', 'lang/custom.json', 'lang/en_us.json', 'lang/zh_cn.json'):
            if sha(data / name) != frozen[Path(name)]:
                raise ValueError('Upgrade changed a preserved file')
        if sha(data / 'players.db') == frozen[Path('players.db')]:
            raise ValueError('Upgrade did not exercise a write')
        shutil.copytree(backup, restored)
        for rel, expected in frozen.items():
            if sha(restored / rel) != expected:
                raise ValueError('Restored file failed checksum comparison')
        phase(previous, restored, 'restore')
        print('VERIFIED', previous.name, sha(previous), candidate.name, sha(candidate), flush=True)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('previous', type=Path)
    parser.add_argument('candidate', type=Path)
    args = parser.parse_args()
    check(args.previous, args.candidate)
