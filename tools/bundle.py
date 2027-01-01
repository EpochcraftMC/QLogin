"""Bundle only the selected release jars, with a per-file upload list and checksums."""
import argparse
import csv
import hashlib
import io
import json
import tempfile
from pathlib import Path
from zipfile import ZipFile, ZIP_STORED

from build import INDEX, RELEASE, ROOT, version
from prepare import LOCK, namespace

LOADERS = {'fabric': 'Fabric', 'quilt': 'Quilt', 'forge': 'Forge', 'neoforge': 'NeoForge', 'paper': 'Paper'}
MAPPINGS = {'legacy': 'Legacy Fabric Intermediary', 'cal': 'Ornithe Calamus', 'inter': 'Fabric Intermediary',
            'named': 'Mojang', 'srg': 'MCP SRG', 'srg-modern': 'Mojang classes + SRG members'}


def selected(mc, paper):
    for loader, folder in LOADERS.items():
        if loader == 'paper':
            continue
        for game, loaders in INDEX.items():
            if (mc and game != mc) or loader not in loaders:
                continue
            tag = f'{RELEASE}-{loader}-{game}'
            jar = ROOT / 'dist' / f'QLogin-{tag}.jar'
            dep = loaders[loader]
            if loader in ('fabric', 'quilt'):
                dep = LOCK[f'deps/{loader}.jar'][0].split('/')[-2]
            yield jar, f'{folder}/{jar.name}', tag, loader, game, dep, MAPPINGS[namespace(game, loader)]
    if not mc or version(mc) >= (1, 12, 2):
        checked = json.loads((ROOT / 'paper/api.json').read_text())
        yield (paper, f'Paper/{paper.name}', f'{RELEASE}-paper', 'paper',
               ' | '.join(checked), 'Spigot API 1.12.2-R0.1-SNAPSHOT', 'Bukkit API')


def bundle(mc, paper, output):
    files = list(selected(mc, paper))
    missing = [str(path) for path, *_ in files if not path.is_file()]
    if missing:
        raise SystemExit('Missing release jars:\n' + '\n'.join(missing))
    if output.suffix.lower() != '.zip' or output.exists():
        raise SystemExit('Choose a new .zip file for the output')
    output.parent.mkdir(parents=True, exist_ok=True)
    upload = io.StringIO()
    rows = csv.writer(upload, lineterminator='\n')
    rows.writerow(['file', 'suggested_version', 'loader', 'minecraft', 'side', 'build_dependency', 'mapping', 'sha256'])
    hashes = {}
    with tempfile.TemporaryDirectory(dir=output.parent) as tmp:
        archive = Path(tmp) / 'release.zip'
        with ZipFile(archive, 'w', ZIP_STORED, allowZip64=True) as z:
            for path, name, tag, loader, game, dep, mapping in files:
                data = path.read_bytes()
                with ZipFile(io.BytesIO(data)) as jar:
                    names = jar.namelist()
                    main = 'paper/QLoginPaper' if loader == 'paper' else 'LoginMod'
                    if 'epochcraft/cn/qlogin/' + main + '.class' not in names or 'org/sqlite/JDBC.class' not in names:
                        raise ValueError('Incomplete jar: ' + name)
                    if any(n.startswith(('dev/qlogincheck/', 'net/minecraft/', 'com/mojang/')) for n in names):
                        raise ValueError('Unexpected test or game classes in ' + name)
                    if jar.testzip() is not None:
                        raise ValueError('Bad jar: ' + name)
                hashes[name] = hashlib.sha256(data).hexdigest()
                rows.writerow([name, tag, loader, game, 'server', dep, mapping, hashes[name]])
                z.writestr(name, data)
            z.writestr('SHA256SUMS.txt', ''.join(f'{value}  {key}\n' for key, value in hashes.items()))
            z.writestr('Modrinth-upload.csv', upload.getvalue().encode('utf-8-sig'))
            for doc in ('README.md', 'MODRINTH.md'):
                z.write(ROOT / doc, doc)
        with ZipFile(archive) as z:
            if z.testzip() is not None or len(z.namelist()) != len(hashes) + 4:
                raise ValueError('Incomplete release archive')
            for name, expected in hashes.items():
                if hashlib.sha256(z.read(name)).hexdigest() != expected:
                    raise ValueError('Checksum mismatch: ' + name)
        archive.rename(output)
    print(f'PASS {output}: {len(hashes)} release jars')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('output', type=Path)
    parser.add_argument('--minecraft', choices=INDEX.keys())
    parser.add_argument('--paper', type=Path,
                        default=ROOT / 'paper/target' / f'QLogin-Paper-1.12.2-26.4.1-{RELEASE}.jar')
    args = parser.parse_args()
    bundle(args.minecraft, args.paper, args.output)
