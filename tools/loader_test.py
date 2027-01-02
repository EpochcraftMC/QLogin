"""Exercise Fabric/Quilt server transformations in a disposable pre-launch process."""
import json
import os
import shutil
import subprocess
import sys
import tempfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from zipfile import ZipFile

from mixins import Symbols, HANDLER
from prepare import ROOT, JAVA, JAVAC, LOCK, prepare, namespace, resolve


def check(mc, loader, release, folder):
    mapped = prepare(mc, loader)
    names = Symbols(mapped, mc, loader)
    mods = folder / 'mods'
    mods.mkdir()
    shutil.copyfile(release, mods / release.name)
    lib = resolve(f'deps/{loader}.jar')
    with ZipFile(lib) as z:
        key = 'fabric-installer.json' if loader == 'fabric' else 'quilt_installer.json'
        info = json.loads(z.read(key))
    keys = [k for k in LOCK if k.startswith('loader/'+loader+'/')]
    with ThreadPoolExecutor(4) as pool:
        cp = [lib, *pool.map(resolve, keys)]
    mode = namespace(mc, loader)
    if mode != 'named':
        cp.append(resolve(f'deps/{mode}/{mc}.jar'))
    server = resolve(f'mc/{mc}.jar')
    with ZipFile(server) as bundle:
        for name in bundle.namelist():
            # Some 1.21.x server bundles include an older ASM. Knot ships its own.
            if '/org/ow2/asm/' in name or not name.endswith('.jar'):
                continue
            if name.startswith('META-INF/versions/'):
                server = folder / 'server.jar'
                server.write_bytes(bundle.read(name))
            elif name.startswith('META-INF/libraries/'):
                library = folder / Path(name).name
                library.write_bytes(bundle.read(name))
                cp.append(library)
    cp.append(server)
    subprocess.run([JAVAC, '-encoding', 'UTF-8', '-proc:none', '-Xlint:-options', '--release',
                    '8', '-cp', lib, '-d', folder, ROOT/'tests/LoaderProbe.java'], check=True)
    with ZipFile(mods / 'probe.jar', 'w') as z:
        z.writestr('fabric.mod.json', json.dumps({
            'schemaVersion':1, 'id':'qlogincheck', 'name':'QLogin test', 'version':'1.0.0',
            'environment':'server', 'entrypoints':{'preLaunch':['dev.qlogincheck.LoaderProbe']}
        }))
        entry = 'dev/qlogincheck/LoaderProbe.class'
        z.write(folder / entry, entry)
    options = ['-Dcheck.handler=' + names.cls(HANDLER), '-Dcheck.entity=' + names.cls('Entity')]
    options.append('-Dcheck.commands=' + names.cls('Commands'))
    options.append('-Dcheck.transport=' + names.cls('Connection'))
    cmd = [JAVA, '-Xmx1500m', '-XX:ActiveProcessorCount=2', '-Djava.awt.headless=true', *options,
           '-cp', os.pathsep.join(map(str,cp)), info['mainClass']['server'], '--help']
    result = subprocess.run(cmd, cwd=folder, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=240)
    print(result.stdout.decode('utf-8',errors='replace'))
    if result.returncode or b'PASS QLogin real loader mixin check' not in result.stdout:
        raise SystemExit(f'{loader} {mc} did not complete pre-launch verification')


if __name__ == '__main__':
    mc, loader = sys.argv[1:]
    version_id = (ROOT / 'VERSION').read_text().strip()
    release = ROOT / 'dist' / f'QLogin-{version_id}-{loader}-{mc}.jar'
    with tempfile.TemporaryDirectory() as tmp:
        check(mc, loader, release, Path(tmp))
