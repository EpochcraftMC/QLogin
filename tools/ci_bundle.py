"""Move compiled JARs between CI jobs without duplicating 179 identical native payloads."""
import csv
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
from zipfile import ZipFile

from build import INDEX, RELEASE, ROOT, java_level
from bundle import selected
from prepare import digest
from guides import package_guides
from world_manifest import HEADERS, verified_worlds

PARTS = ROOT / 'build/parts'
CANDIDATE = ROOT / 'build/candidate'
PAYLOAD = ROOT / 'build/verified'
SHARED = PARTS / 'sqlite-natives.bin'


def split(jar):
    PARTS.mkdir(parents=True, exist_ok=True)
    raw = jar.read_bytes()
    with ZipFile(jar) as z:
        entries = z.infolist()
        native = [i for i, item in enumerate(entries) if item.filename.startswith('org/sqlite/native/')]
        if not native or native != list(range(native[0], native[-1] + 1)):
            raise ValueError('Expected contiguous native libraries')
        start = entries[native[0]].header_offset
        end = entries[native[-1] + 1].header_offset if native[-1] + 1 < len(entries) else z.start_dir
    if jar.name == f'QLogin-{RELEASE}-fabric-1.12.2.jar':
        SHARED.write_bytes(raw[start:end])
    # Keep the original local headers and central directory. No recompression or re-signing.
    result = PARTS / jar.name
    result.with_suffix('.head').write_bytes(raw[:start])
    result.with_suffix('.tail').write_bytes(raw[end:])
    result.with_suffix('.sha256').write_text(hashlib.sha256(raw).hexdigest())
    print('Verified input', jar.name, digest(jar))


def write_table(name, columns, rows):
    with (CANDIDATE / name).open('w', encoding='utf-8', newline='') as stream:
        out = csv.writer(stream, lineterminator='\n')
        out.writerow(columns)
        out.writerows(rows)


def assemble():
    expected = {(row['mc'], row['loader']) for row in json.loads(os.environ['MATRIX'])['include']}
    all_pairs = {(mc, loader) for mc, choices in INDEX.items() for loader in choices}
    if not expected or not expected <= all_pairs:
        raise ValueError('Unexpected matrix')
    full = expected == all_pairs
    suffix = 'all' if full else 'sample'
    common = SHARED.read_bytes()
    expected_names = {f'QLogin-{RELEASE}-{loader}-{mc}' for mc, loader in expected}
    for ext in ('sha256', 'head', 'tail'):
        if {path.stem for path in PARTS.glob('*.'+ext)} != expected_names:
            raise ValueError('Missing or unexpected ' + ext + ' in workflow artifacts')
    CANDIDATE.mkdir(parents=True, exist_ok=False)
    PAYLOAD.mkdir(parents=True, exist_ok=False)
    build_only = os.environ.get('BUILD_ONLY') == 'true'
    baselines = {} if build_only else json.loads((ROOT / 'tests/baseline-1.2.1.json').read_text())
    paper, = (ROOT / 'paper/target').glob('QLogin-Paper-*.jar')
    run = os.environ['GITHUB_SERVER_URL'] + '/' + os.environ['GITHUB_REPOSITORY'] + '/actions/runs/' + os.environ['GITHUB_RUN_ID']
    hashes, matrix, runtime, upgrade, uploads = {}, [], [], [], []
    api = json.loads((ROOT / 'paper/api.json').read_text())
    members = 0 if build_only else int(os.environ['API_MEMBERS'])
    if not build_only and (members <= 0 or len(api) != 53):
        raise ValueError('Review updated Paper API coverage before packaging')
    if full and (len(expected) != 179 or len(INDEX) != 54 or (not build_only and len(baselines) != 180)):
        raise ValueError('Review changed release matrix and baseline before packaging')
    for jar, name, tag, loader, game, dependency, mapping in selected(None, paper):
        dest = PAYLOAD / name
        if loader == 'paper':
            levels = [8, 16, 17, 21, 25]
            mode = 'Spigot API checks and shaded plugin'
            label = '1.12.2 - 26.4.1'
            checked = os.environ['PAPER_SHA']
            data = jar.read_bytes()
        else:
            if (game, loader) not in expected:
                continue
            part = PARTS / jar.name
            checked = part.with_suffix('.sha256').read_text()
            data = part.with_suffix('.head').read_bytes() + common + part.with_suffix('.tail').read_bytes()
            levels = [java_level(game)]
            label = game
            mode = 'Real loader pre-launch with mixins' if loader in ('fabric','quilt') else 'Compiled against pinned FML and server'
        if hashlib.sha256(data).hexdigest() != checked:
            raise ValueError('Artifact differs from compiled JAR: ' + name)
        dest.parent.mkdir(exist_ok=True)
        dest.write_bytes(data)
        with ZipFile(dest) as z:
            if z.testzip() is not None or len(z.namelist()) != len(set(z.namelist())):
                raise ValueError('Invalid JAR: ' + name)
            if any(n.startswith(('net/minecraft/', 'com/mojang/', 'dev/qlogincheck/')) for n in z.namelist()):
                raise ValueError('Unexpected class: ' + name)
        hashes[name] = checked
        result = 'not tested' if build_only else 'pass'
        matrix.append([label, name.split('/')[0], dependency, mapping, '/'.join(map(str, levels)), RELEASE,
                       dest.name, 'success', run, 'Build only' if build_only else mode,
                       checked, result, 'not tested', result])
        if not build_only:
            for java in levels:
                runtime.append([dest.name, checked, loader, label, java, 'pass'])
            previous = dest.name.replace(RELEASE, '1.2.1')
            upgrade.append([previous, baselines[previous], dest.name, checked, 'pass'])
        uploads.append([name, tag, loader, game, 'server', dependency, mapping, checked])
    if len(hashes) != len(expected) + 1 or (not build_only and len(runtime) != len(hashes) + 4):
        raise ValueError('Incomplete verification manifest')
    tested, checks = ({}, []) if build_only else verified_worlds(hashes, paper, run)
    for row in matrix:
        row[12] = tested.get(row[6], 'not tested')
    write_table('server-checks.csv', HEADERS, checks)
    metadata = dict(version=RELEASE, commit=os.environ['GITHUB_SHA'], ci_run=run, coverage=suffix,
                    build_only=build_only, packages=len(hashes), runtime_checks=len(runtime), upgrade_checks=len(upgrade),
                    paper_apis=0 if build_only else len(api), paper_api_members=members, world_checks=len(checks),
                    packages_with_world_checks=len(tested))
    (CANDIDATE / 'BUILD-INFO.json').write_text(json.dumps(metadata, indent=2) + '\n')
    write_table('paper-api.csv', ['minecraft','api_check','members','spigot_api','api_sha256','artifact_url',
                'plugin_sha256','ci_run'], [[version,'pass',members,url.split('/')[-1],sha,url,os.environ['PAPER_SHA'],run]
                                          for version,(url,sha) in api.items() if not build_only])
    write_table('support-matrix.csv', ['minecraft','loader','build_dependency','mapping','game_java','version',
                'file','ci_result','ci_run','platform_check','sha256','runtime_result','world_result','upgrade_restore'], matrix)
    write_table('runtime-checks.csv', ['file','sha256','loader','minecraft','java_runtime','result'], runtime)
    write_table('upgrade-checks.csv', ['previous','previous_sha256','candidate','sha256','upgrade_restore'], upgrade)
    write_table('Modrinth-upload.csv', ['file','suggested_version','loader','minecraft','side','build_dependency',
                                       'mapping','sha256'], uploads)
    write_table('CurseForge-upload.csv', ['file','suggested_version','loader','minecraft','side','build_dependency',
                                         'mapping','sha256'], [row for row in uploads if row[2] != 'paper'])
    (CANDIDATE / 'SHA256SUMS.txt').write_text(''.join(f'{value}  {name}\n' for name, value in hashes.items()))
    for path in CANDIDATE.iterdir():
        shutil.copy2(path, PAYLOAD / path.name)
    # Include the matching guides and generated checks, never a previous version's evidence or a live data folder.
    for name in ('LICENSE', 'tools/export_beacon.py', 'tools/export-mixauth.sql'):
        (PAYLOAD / name).parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(ROOT / name, PAYLOAD / name)
    (PAYLOAD / 'docs').mkdir()
    for name in ['paper-api.csv','runtime-checks.csv','support-matrix.csv','upgrade-checks.csv','server-checks.csv']:
        shutil.copy2(CANDIDATE / name, PAYLOAD / 'docs' / name)
    package_guides(PAYLOAD, os.environ['GITHUB_SERVER_URL'] + '/' + os.environ['GITHUB_REPOSITORY'],
                   os.environ['GITHUB_SHA'])
    seven = shutil.which('7z') or shutil.which('7zz')
    if not seven:
        raise RuntimeError('7-Zip is required on the packaging runner')
    archive = CANDIDATE / f'QLogin-{RELEASE}-{suffix}.7z'
    subprocess.run([seven, 'a', '-t7z', '-mx=3', '-m0=lzma2:d=32m', '-mmt=2', '-ms=on', archive, '.'],
                   cwd=PAYLOAD, check=True)
    subprocess.run([seven, 't', archive], check=True)
    (CANDIDATE / 'ARCHIVE-SHA256.txt').write_text(digest(archive) + '  ' + archive.name + '\n')
    print('Packaged', len(hashes), 'JARs,', len(upgrade), 'upgrade checks,', len(runtime), 'JVM checks')


if __name__ == '__main__':
    if sys.argv[1:] == ['assemble']:
        assemble()
    elif len(sys.argv) == 3 and sys.argv[1] == 'split':
        split(Path(sys.argv[2]))
    else:
        raise SystemExit('Usage: ci_bundle.py split FILE | assemble')
