"""Run SQLite and login tests using the classes actually packed in a release jar."""
import os
import subprocess
import sys
import tempfile
from pathlib import Path
from prepare import JAVA, JAVAC, ROOT, resolve

jar = Path(sys.argv[1]).resolve()
with tempfile.TemporaryDirectory() as tmp:
    cp = os.pathsep.join(map(str,[jar, resolve('deps/gson.jar'),tmp]))
    subprocess.run([JAVAC,'-encoding','UTF-8','-proc:none','-cp',cp,'-d',tmp,ROOT/'tests/GateTest.java'], check=True)
    subprocess.run([JAVA,'-cp',cp,'top.chenray.qlogin.GateTest'], cwd=tmp, check=True, timeout=90)
