"""Test the actual release mod with SQLite, sign-in state and optional identity bridges."""
import os
import subprocess
import sys
import tempfile
from pathlib import Path
from prepare import JAVA, JAVAC, ROOT, resolve

jar = Path(sys.argv[1]).resolve()
with tempfile.TemporaryDirectory() as tmp:
    cp = os.pathsep.join(map(str, [jar, resolve('deps/gson.jar'), tmp]))
    tests = [ROOT / 'tests/GateTest.java', *(ROOT / 'tests/identity').glob('*.java')]
    subprocess.run([JAVAC, '-encoding', 'UTF-8', '-proc:none', '-cp', cp, '-d', tmp, *tests], check=True)
    for name in ('GateTest', 'IdentityTest'):
        subprocess.run([JAVA, '--enable-native-access=ALL-UNNAMED', '-Djava.io.tmpdir=' + tmp, '-cp', cp,
                        'epochcraft.cn.qlogin.' + name], cwd=tmp, check=True, timeout=120)
