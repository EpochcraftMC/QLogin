"""Resolve pinned classpaths. Never put game classes or mappings into release jars."""
import hashlib
import json
import os
import shutil
import subprocess
import tempfile
import time
from pathlib import Path
from zipfile import ZipFile
from concurrent.futures import ThreadPoolExecutor

ROOT = Path(__file__).resolve().parents[1]
CACHE = Path(os.environ.get('QLOGIN_CACHE', ROOT / '.cache')).resolve()
INDEX = json.loads((ROOT / 'versions.json').read_text(encoding='utf-8'))
LOCK = json.loads((ROOT / 'tools/dependencies.json').read_text(encoding='utf-8'))
JAVA_HOME = Path(os.environ['JAVA_HOME']) / 'bin' if os.environ.get('JAVA_HOME') else Path(shutil.which('java')).parent
JAVA, JAVAC = (str(JAVA_HOME / name) for name in ('java', 'javac'))


def version(mc):
    return tuple(map(int, mc.split('.')))


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def resolve(key):
    path = CACHE / key
    url, sha = LOCK[key]
    if path.is_file() and digest(path) == sha:
        return path
    path.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(dir=path.parent, delete=False) as tmp:
        pending = Path(tmp.name)
    try:
        forge = 'https://maven.minecraftforge.net/'
        urls = [url]
        if url.startswith(forge) and not url.startswith(forge + 'releases/'):
            # Forge serves the same Maven coordinates on the explicit releases route.
            # The default route sometimes returns a transient 404 on hosted runners.
            coordinate = url[len(forge):]
            urls.append(forge + 'releases/' + coordinate)
            if coordinate.startswith('org/spongepowered/mixin/'):
                urls.extend(base + coordinate for base in ('https://repo.spongepowered.org/repository/maven-public/',
                                                            'https://repo.spongepowered.org/maven/'))
        for attempt in range(max(4, len(urls)) if len(urls) > 1 else 1):
            if attempt:
                time.sleep(2 ** attempt)
            candidate = urls[attempt % len(urls)]
            result = subprocess.run(['curl', '--fail', '--silent', '--show-error', '--location',
                                     '--retry', '2' if len(urls) > 1 else '4', '--connect-timeout', '20',
                                     '--max-time', '180', '--output', str(pending), candidate])
            if result.returncode == 0:
                if digest(pending) == sha:
                    pending.replace(path)
                    break
                raise ValueError(f'Checksum mismatch for {key}')
            print('Dependency unavailable:', key, 'attempt', attempt + 1, flush=True)
        else:
            result.check_returncode()
    finally:
        pending.unlink(missing_ok=True)
    return path


def namespace(mc, loader):
    v = version(mc)
    if v >= (26,):
        return 'named'
    if loader in ('fabric', 'quilt'):
        return INDEX[mc][loader]
    if loader == 'neoforge' and v >= (1, 20, 2) or v >= (1, 20, 6):
        return 'named'
    return 'srg-modern' if v >= (1, 17) else 'srg'


def libraries(mc, loader):
    v = version(mc)
    if loader in ('fabric', 'quilt'):
        return [f'deps/{loader}.jar']
    if loader == 'forge':
        libs = [f'deps/forge/{mc}.jar']
        if v >= (1, 17):
            libs.append(f'deps/fml/{mc}.jar')
        elif v >= (1, 13):
            libs.append(f'deps/bus/{mc}.jar')
        return libs
    module = 'language-java' if v < (1, 20, 4) else 'loader'
    return [f'deps/neo/{mc}.jar', f'deps/fmlneo/{mc}-{module}.jar']


def prepare(mc, loader):
    mode = namespace(mc, loader)
    base = CACHE / 'mapped' / f'{mc}-{mode}'
    base.mkdir(parents=True, exist_ok=True)
    inputs = [f'mc/{mc}.jar', 'deps/tiny.jar']
    mappings = f'mc/{mc}.txt'
    if mappings in LOCK:
        inputs.append(mappings)
    extra = []
    if mode.startswith('srg'):
        inputs.append(f'deps/mcp/{mc}.zip')
        if version(mc) < (1, 13):
            extra = [f'deps/forge/{mc}.jar']
    elif mode != 'named':
        inputs.append(f'deps/{mode}/{mc}.jar')
    inputs.extend(extra)
    source = ROOT / 'tools/Namespace.java'
    stamp = base / 'inputs'
    fingerprint = digest(source) + digest(Path(__file__)) + ''.join(LOCK[k][1] for k in inputs)
    output = base / 'server.jar'
    index = base / 'symbols.txt'
    if output.exists() and index.exists() and stamp.exists() and stamp.read_text() == fingerprint:
        return base
    stamp.unlink(missing_ok=True)
    with ThreadPoolExecutor(4) as pool:
        list(pool.map(resolve, inputs))
    server = CACHE / inputs[0]
    with ZipFile(server) as jar:
        for name in jar.namelist():
            if name.startswith('META-INF/versions/') and name.endswith('.jar'):
                server = base / 'vanilla.jar'
                server.write_bytes(jar.read(name))
            if name.startswith('META-INF/libraries/') and name.endswith('.jar'):
                if any(part in name for part in ('/brigadier/', '/authlib/', '/datafixerupper/', '/netty-all/', '/netty-common/', '/netty-transport/', '/guava/', '/joml/', '/jspecify/', '/fastutil/')):
                    (base / name.split('/')[-1]).write_bytes(jar.read(name))
    mapping = base / 'none'
    if mode.startswith('srg'):
        with ZipFile(CACHE / f'deps/mcp/{mc}.zip') as z:
            name = 'joined.srg' if extra else 'config/joined.tsrg'
            mapping = base / Path(name).name
            mapping.write_bytes(z.read(name))
    elif mode != 'named':
        with ZipFile(CACHE / f'deps/{mode}/{mc}.jar') as z:
            mapping = base / 'mapping.tiny'
            mapping.write_bytes(z.read('mappings/mappings.tiny'))
    jar = CACHE / 'deps/tiny.jar'
    subprocess.run([JAVAC, '-encoding', 'UTF-8', '-proc:none', '-cp', jar, '-d', base, source], check=True)
    subprocess.run([JAVA, '-Xmx1G', '-XX:ActiveProcessorCount=3', '-cp', os.pathsep.join(map(str, [base, jar])),
                    'Namespace', mode, CACHE / mappings, mapping, output, index, server,
                    *(CACHE / key for key in extra)], check=True)
    stamp.write_text(fingerprint)
    return base
