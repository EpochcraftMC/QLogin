"""Disposable host preparation for the repository's loopback acceptance workflow."""
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from zipfile import ZipFile
import base64
import json
import os
import re
import shutil
import subprocess
import sys

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parents[1] / 'tools'))
from prepare import ROOT, LOCK, INDEX, JAVA, JAVAC, namespace, digest, resolve, version
from world_manifest import GAMES, HOSTS

MC = os.environ['QLOGIN_GAME']
if MC not in GAMES:
    raise ValueError('Unknown loopback game')
HOST_JAVA = str(Path(os.environ['GAME_HOME']) / 'bin/java')
PORT = 28543
LOCK.update({'world/' + key + '.jar': value for key, value in HOSTS.items()})


def paper(folder, jar, host, vanilla):
    binary = resolve(f'world/{host}-{MC}.jar')
    with ZipFile(binary) as z:
        name = 'mojang_' + MC + '.jar'
        if 'patch.properties' in z.namelist():
            text = z.read('patch.properties').decode()
            expected = re.search('originalHash=([0-9a-fA-F]{64})', text)[1].lower()
        elif 'patch.json' in z.namelist():
            expected = json.loads(z.read('patch.json'))['originalHash'].lower()
        else:
            expected, _, name = z.read('META-INF/download-context').decode().strip().split('\t')
    if name != 'mojang_' + MC + '.jar' or digest(vanilla) != expected:
        raise ValueError('Unexpected vanilla server reference')
    (folder / 'cache').mkdir()
    shutil.copyfile(vanilla, folder / 'cache' / name)
    plugins = folder / 'plugins'
    (plugins / 'bStats').mkdir(parents=True)
    (plugins / 'bStats/config.yml').write_text('enabled: false\nserverUuid: 00000000-0000-4000-8000-000000000001\n')
    (folder / 'bukkit.yml').write_text('settings:\n  connection-throttle: -1\n  allow-end: false\n')
    (folder / 'spigot.yml').write_text('commands:\n  log: false\n')
    (folder / 'permissions.yml').write_text(
        'fixture.viewlist:\n  default: true\n  children:\n    minecraft.command.list: true\n    bukkit.command.list: true\n')
    LOCK['spigot/1.12.2.jar'] = json.loads((ROOT / 'paper/api.json').read_text())['1.12.2']
    classes = folder / 'fixture'
    subprocess.run([JAVAC, '-encoding', 'UTF-8', '-proc:none', '-Xlint:-options', '--release', '8',
                    '-cp', os.pathsep.join(map(str, [jar, resolve('spigot/1.12.2.jar')])), '-d', classes,
                    *sorted((ROOT / 'tests/paper').glob('*.java'))], check=True)
    with ZipFile(plugins / 'QLoginWorldCheck.jar', 'w') as z:
        for f in (classes / 'dev').rglob('*.class'):
            z.write(f, f.relative_to(classes).as_posix())
        z.write(ROOT / 'tests/paper/plugin.yml', 'plugin.yml')
    return ['-jar', binary], binary.name, HOSTS[host + '-' + MC][0].split('/')[-1]


def knot(folder, host, vanilla):
    lib = resolve('deps/' + host + '.jar')
    with ZipFile(lib) as z:
        meta = json.loads(z.read('fabric-installer.json' if host == 'fabric' else 'quilt_installer.json'))
    keys = [k for k in LOCK if k.startswith('loader/' + host + '/')]
    with ThreadPoolExecutor(4) as pool:
        cp = [lib, *pool.map(resolve, keys)]
    mode = namespace(MC, host)
    if mode != 'named':
        cp.append(resolve(f'deps/{mode}/{MC}.jar'))
    options = []
    if version(MC) < (1, 18):
        if host == 'quilt':
            options = ['-Dloader.gameJarPath=' + str(vanilla)]
        else:
            cp.append(vanilla)
    with ZipFile(vanilla) as z:
        for name in z.namelist():
            if '/org/ow2/asm/' in name or not name.endswith('.jar'):
                continue
            if name.startswith(('META-INF/libraries/', 'META-INF/versions/')):
                f = folder / Path(name).name
                f.write_bytes(z.read(name))
                cp.append(f)
    return [*options, '-cp', os.pathsep.join(map(str, cp)), meta['mainClass']['server']], lib.name, \
        LOCK['deps/' + host + '.jar'][0].split('/')[-2]


def legacy_forge(folder, vanilla):
    libraries = json.loads((HERE / 'legacy-forge.json').read_text())
    forge = resolve('deps/forge/1.12.2.jar')
    shutil.copyfile(forge, folder / 'forge.jar')
    shutil.copyfile(vanilla, folder / 'minecraft_server.1.12.2.jar')
    with ZipFile(forge) as z:
        text = z.read('META-INF/MANIFEST.MF').decode().replace('\r\n ', '')
        entries = re.search(r'Class-Path: ([^\r\n]+)', text)[1].split()
    if {s[len('libraries/'):] for s in entries if s.startswith('libraries/')} != set(libraries):
        raise ValueError('Update legacy Forge library pins')

    def fetch(name):
        path = 'world/legacy/' + name
        # Keep LaunchWrapper's original paths. Maven Central uses the Scala modules
        # group and the unmodified 1.0.2 version for the two continuations artifacts.
        central = name.replace('1.0.2_mc', '1.0.2')
        if name.startswith(('org/scala-lang/scala-xml_', 'org/scala-lang/scala-swing_',
                            'org/scala-lang/scala-parser-combinators_')):
            central = name.replace('org/scala-lang/', 'org/scala-lang/modules/', 1)
        for url in ('https://repo.maven.apache.org/maven2/' + central,
                    'https://libraries.minecraft.net/' + name,
                    'https://maven.minecraftforge.net/' + name):
            LOCK[path] = (url, libraries[name])
            try:
                jar = resolve(path)
            except subprocess.CalledProcessError:
                continue
            target = folder / 'libraries' / name
            target.parent.mkdir(exist_ok=True, parents=True)
            shutil.copyfile(jar, target)
            return
        raise RuntimeError('Missing pinned legacy library ' + name)

    with ThreadPoolExecutor(4) as pool:
        list(pool.map(fetch, libraries))
    return ['-jar', 'forge.jar'], forge.name, INDEX[MC]['forge']


def fml(folder, host, vanilla):
    if MC == '1.12.2':
        return legacy_forge(folder, vanilla)
    installer = resolve(f'world/{host}-{MC}.jar')
    base = folder / 'libraries/net/minecraft/server' / MC
    base.mkdir(parents=True)
    shutil.copyfile(vanilla, base / ('server-' + MC + '.jar'))
    if version(MC) < (1, 18):
        shutil.copyfile(vanilla, folder / ('minecraft_server.' + MC + '.jar'))
    result = subprocess.run([JAVA, '-Xmx1500M', '-XX:ActiveProcessorCount=2', '-Djava.awt.headless=true',
                             '-jar', installer, '--installServer'], cwd=folder, stdout=subprocess.PIPE,
                            stderr=subprocess.STDOUT, timeout=420)
    if result.returncode:
        # The installer runs before creation of any disposable accounts.
        print(result.stdout.decode('utf-8', 'replace')[-2400:])
        raise RuntimeError('Server installation failed')
    args = next(folder.glob('libraries/net/*/*/*/unix_args.txt'), None)
    start = ['@' + args.relative_to(folder).as_posix()] if args else ['-jar', next(folder.glob('*-shim.jar'))]
    return start, installer.name, INDEX[MC][host]


def setup(folder, host, jar, name, ordinary, password, key):
    vanilla = resolve('mc/' + MC + '.jar')
    plugin = host in ('paper', 'leaf')
    if plugin:
        start, _, build = paper(folder, jar, host, vanilla)
    elif host in ('fabric', 'quilt'):
        start, _, build = knot(folder, host, vanilla)
    else:
        start, _, build = fml(folder, host, vanilla)
    level = 'flat' if version(MC) < (1, 18) else 'minecraft\\:flat'
    (folder / 'server.properties').write_text(
        f'server-ip=127.0.0.1\nserver-port={PORT}\nwhite-list=true\nonline-mode=false\nenforce-secure-profile=false\n'
        'management-server-enabled=false\nenable-rcon=false\nenable-query=false\nenable-command-block=false\nspawn-protection=0\n'
        f'allow-nether=false\nlevel-type={level}\nlevel-seed=100\nview-distance=6\n'
        'simulation-distance=4\nmax-players=3\ndifficulty=peaceful\npause-when-empty-seconds=-1\n')
    (folder / 'eula.txt').write_text('eula=true\n')
    installed = folder / ('plugins' if plugin else 'mods') / jar.name
    installed.parent.mkdir(exist_ok=True)
    shutil.copyfile(jar, installed)
    config = folder / ('plugins/QLoginPaper' if plugin else 'config/loginmod')
    config.mkdir(parents=True, exist_ok=True)
    (config / 'loginmod.json').write_text('{"login_timeout_seconds":180,"reminder_seconds":0}')
    cp = os.pathsep.join(map(str, [jar, resolve('deps/gson.jar'), folder / 'seed']))
    subprocess.run([JAVAC, '-proc:none', '-cp', cp, '-d', folder / 'seed', HERE / 'Seed.java'], check=True)
    subprocess.run([JAVA, '-cp', cp, 'epochcraft.cn.qlogin.Seed', config, name, ordinary, folder], check=True, timeout=60,
                   env=dict(os.environ, FIXTURE_PASSWORD=password, FIXTURE_SEED=base64.b32encode(key).decode('ascii')))
    return start, installed, build
