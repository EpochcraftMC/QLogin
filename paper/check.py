"""Check the unmodified release plugin against the available Spigot API releases."""
import json
import os
import subprocess
import sys
import tempfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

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
                here / 'CheckApi.java', here / 'PaperTest.java', '-classpath',
                os.pathsep.join(map(str, (asm, plugin, apis[0])))], check=True)
subprocess.run([JAVA, '-cp', os.pathsep.join(map(str, (asm, target))), 'CheckApi', plugin, *apis], check=True)
with tempfile.TemporaryDirectory() as folder:
    subprocess.run([JAVA, '--enable-native-access=ALL-UNNAMED', '-Djava.io.tmpdir=' + folder, '-cp',
                    os.pathsep.join(map(str, (target, plugin, apis[0]))),
                    'epochcraft.cn.qlogin.paper.listener.PaperTest', folder], check=True)
