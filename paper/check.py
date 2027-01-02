"""Check the unmodified release plugin against the available Spigot API releases."""
import hashlib
import json
import os
import re
import subprocess
import sys
import tempfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from zipfile import ZipFile

here = Path(__file__).resolve().parent
sys.path.insert(0, str(here.parent / 'tools'))
from prepare import JAVA, JAVAC, LOCK, resolve

tests = json.loads((here / 'api.json').read_text())
keys = {f'spigot/{v}.jar': dep for v, dep in tests.items()}
LOCK.update(keys)
with ThreadPoolExecutor(5) as pool:
    apis = list(pool.map(resolve, keys))
asm = resolve('deps/tiny.jar')
target = here / 'target'
plugin, = target.glob('QLogin-Paper-*.jar')
subprocess.run([JAVAC, '-proc:none', '-encoding', 'UTF-8', '-d', target,
                here / 'CheckApi.java', '-classpath',
                os.pathsep.join(map(str, (asm, plugin, apis[0])))], check=True)
report = subprocess.run([JAVA, '-cp', os.pathsep.join(map(str, (asm, target))), 'CheckApi', plugin, *apis],
                        check=True, text=True, stdout=subprocess.PIPE).stdout
print(report, end='')
verified = re.findall(r'^PASS (\S+) \((\d+) members\)$', report, flags=re.MULTILINE)
if [row[0] for row in verified] != [path.name for path in apis] or len({row[1] for row in verified}) != 1:
    raise ValueError('Incomplete Spigot API verification')
if os.getenv('GITHUB_OUTPUT'):
    with open(os.environ['GITHUB_OUTPUT'], 'a', encoding='utf-8') as out:
        print('members=' + verified[0][1], file=out)
subprocess.run([JAVAC, '-proc:none', '-encoding', 'UTF-8', '--release', '8', '-Xlint:-options',
                '-d', target, here / 'PaperTest.java', *(here.parent / 'tests/identity').glob('*.java'),
                '-classpath', os.pathsep.join(map(str, (plugin, apis[0])))],
               check=True)
runtimes = {25: JAVA}
for level in (8, 16, 17, 21):
    if os.getenv('TEST_JAVA_' + str(level)):
        runtimes[level] = Path(os.environ['TEST_JAVA_' + str(level)]) / 'bin/java'
for level, runtime in runtimes.items():
    with tempfile.TemporaryDirectory() as folder:
        opts = ['--enable-native-access=ALL-UNNAMED'] if level >= 24 else []
        print('Test packaged plugin on Java', level, flush=True)
        subprocess.run([runtime, *opts, '-Djava.io.tmpdir=' + folder, '-cp',
                        os.pathsep.join(map(str, (target, plugin, apis[0]))),
                        'epochcraft.cn.qlogin.paper.listener.PaperTest', folder], check=True)
        subprocess.run([runtime, *opts, '-Djava.io.tmpdir=' + folder, '-cp',
                        os.pathsep.join(map(str, (target, plugin, apis[0]))),
                        'epochcraft.cn.qlogin.IdentityTest'], check=True, timeout=120)

# Compare unpacked entries across Maven hosts. Maven writes pom.properties
# and the plugin's own text resources with the host's line endings.
with ZipFile(plugin) as jar:
    assert jar.testzip() is None
    content = hashlib.sha256()
    for name in sorted(jar.namelist()):
        if name.endswith('/'):
            continue
        data = jar.read(name)
        if name.endswith(('.properties', '.xml', '.txt', '.yml', '.md', '.json')):
            data = data.replace(b'\r\n', b'\n')
        content.update(name.encode() + b'\0' + hashlib.sha256(data).digest())
    print('CONTENTS', plugin.name, content.hexdigest(), flush=True)
print('PASS', plugin.name, hashlib.sha256(plugin.read_bytes()).hexdigest(), flush=True)
