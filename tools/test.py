"""Test the actual release mod with SQLite, sign-in state and optional identity bridges."""
import os
import subprocess
import sys
import tempfile
from pathlib import Path
from zipfile import ZipFile
from prepare import JAVA, JAVAC, ROOT, INDEX, resolve, version


def check_command_tree(jar, mc, tmp):
    # The dedicated server now converts every argument into a client suggestion node.
    # Use the checksum-verified server bundle that supplied the compile classpath.
    entries = [jar, resolve('deps/mixin.jar')]
    with ZipFile(resolve('mc/' + mc + '.jar')) as archive:
        for name in archive.namelist():
            if name.endswith('.jar') and name.startswith(('META-INF/libraries/', 'META-INF/versions/')):
                path = Path(tmp) / Path(name).name
                if path.exists():
                    raise ValueError('Duplicate server library: ' + path.name)
                path.write_bytes(archive.read(name))
                entries.append(path)
    subprocess.run([JAVA, '-XX:ActiveProcessorCount=2', '-cp', os.pathsep.join(map(str, entries)),
                    ROOT / 'tests/CommandTreeProbe.java'], cwd=tmp, check=True, timeout=120)


jar = Path(sys.argv[1]).resolve()
with tempfile.TemporaryDirectory() as tmp:
    cp = os.pathsep.join(map(str, [jar, resolve('deps/gson.jar'), tmp]))
    tests = [ROOT / 'tests/GateTest.java', *(ROOT / 'tests/identity').glob('*.java')]
    subprocess.run([JAVAC, '-encoding', 'UTF-8', '-proc:none', '-cp', cp, '-d', tmp, *tests], check=True)
    for name in ('GateTest', 'IdentityTest'):
        subprocess.run([JAVA, '--enable-native-access=ALL-UNNAMED', '-Djava.io.tmpdir=' + tmp, '-cp', cp,
                        'epochcraft.cn.qlogin.' + name], cwd=tmp, check=True, timeout=120)
    mc = jar.stem.rsplit('-', 1)[-1]
    if mc in INDEX and version(mc) >= (26, 4):
        check_command_tree(jar, mc, tmp)
