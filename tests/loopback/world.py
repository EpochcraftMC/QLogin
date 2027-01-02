"""Run a disposable loopback world with the exact workflow artifact. No world or log leaves the runner."""
from contextlib import contextmanager
from pathlib import Path
import hmac
import json
import os
import queue
import re
import secrets
import struct
import subprocess
import sys
import tempfile
import threading
import time

from hosts import HERE, ROOT, MC, PORT, HOST_JAVA, setup, digest
from translation import CLIENT_PORT, prepare_proxy
from world_manifest import java_level, profile, version
from reset import private_reset

TRANSLATED = MC.startswith('26.')


class Process:
    def __init__(self, folder, args, capture=False):
        self.lines = queue.Queue()
        self.history = []
        self.child = subprocess.Popen(args, cwd=folder, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                                      stderr=subprocess.STDOUT, text=True, encoding='utf-8', errors='replace')
        def read():
            for line in self.child.stdout:
                clean = re.sub(r'\x1b\[[0-9;]*m', '', line.strip())
                if not capture and clean.startswith('KICKED '):
                    print('Client disconnect categories:', ' '.join(re.findall('[a-z]+', clean[7:]))[:170])
                    clean = 'KICKED'
                if capture:
                    self.history.append(clean)
                self.lines.put(clean)
            self.lines.put(None)
        self.reader = threading.Thread(target=read, daemon=True)
        self.reader.start()

    def send(self, line):
        self.child.stdin.write(line + '\n')
        self.child.stdin.flush()

    def wait(self, pattern, timeout=20):
        end = time.monotonic() + timeout
        while time.monotonic() < end:
            try:
                line = self.lines.get(timeout=1)
            except queue.Empty:
                continue
            if line is None:
                raise RuntimeError('Process ended before ' + pattern)
            if re.search(pattern, line):
                return line
        raise TimeoutError(pattern)

    def expect(self, command, expected, timeout=30):
        self.send(command)
        try:
            tag = self.wait('^(SPAWNED|KICKED|ENDED|ERROR|ON|OFF|MISSING|ACCOUNT|BLOCKED|LIST|'
                            'LITERALS|EXTRA|INCOMPLETE|NO_COMPLETIONS|FACTOR|AUTH|LOGOUT|DOCTOR|'
                            'DENIED|HOST_DENIED|CHANGED|CONSOLE|MENU)$', timeout)
        except TimeoutError:
            raise TimeoutError('Client did not report ' + str(expected)) from None
        if tag not in (expected if isinstance(expected, tuple) else (expected,)):
            raise AssertionError('Client reported ' + tag + ', expected ' + str(expected))
        return tag

    def stop(self, line, timeout):
        if self.child.poll() is None:
            try:
                self.send(line)
                self.child.wait(timeout)
            except (OSError, subprocess.TimeoutExpired):
                self.child.terminate()
                try:
                    self.child.wait(10)
                except subprocess.TimeoutExpired:
                    self.child.kill()
                    self.child.wait()
        self.reader.join(5)


@contextmanager
def running(folder, cmd):
    if 'server-ip=127.0.0.1' not in (folder / 'server.properties').read_text().splitlines():
        raise RuntimeError('Loopback only')
    server = Process(folder, [HOST_JAVA, '-Dlog4j2.formatMsgNoLookups=true', '-Xms384m', '-Xmx2200m', '-XX:ActiveProcessorCount=2', '-Djava.awt.headless=true',
                             '-Dterminal.ansi=false', '-Dterminal.jline=false', '-Dfile.encoding=UTF-8',
                             *cmd, 'nogui'], True)
    client = proxy = None
    try:
        server.wait(r'Done \(.*\)!', 320)
        if TRANSLATED:
            route = folder / 'proxy'
            proxy = Process(route, prepare_proxy(route), True)
            listener = proxy.wait('Listening on', 90)
            if '127.0.0.1:' + str(CLIENT_PORT) not in listener:
                raise RuntimeError('Unexpected bridge listener')
            proxy.wait(r'Done \(', 90)
            time.sleep(2)
            # Report only the target protocol found in the generated configuration.
            cfg = route / 'plugins/viaversion/config.yml'
            if 'lobby: 779' not in cfg.read_text():
                raise AssertionError('Target protocol changed during loading')
        client = Process(folder, ['node', HERE / 'client.js', str(CLIENT_PORT if TRANSLATED else PORT),
                                  '26.1' if TRANSLATED else MC])
        yield server, client, proxy
    except Exception:
        # Only diagnostic categories, never raw server, player or authentication data.
        categories = ('Exception', 'QCHECK FAIL', 'LinkageError', 'Incompatible', 'QLogin initialization failed',
                      'Authentication unavailable', 'NoClassDefFoundError', 'Mixin apply', 'Failed to load',
                      'Failed to download', 'Could not find', 'lost connection', 'UnsupportedClassVersionError')
        print('Host observations:', {k: sum(k in line for line in server.history) for k in categories
                                     if any(k in line for line in server.history)}, flush=True)
        # Restrict failure output to Java exception types and engine/adapter call sites.
        types = sorted({match for line in server.history
                        for match in re.findall(r'\b[A-Za-z]+(?:Exception|Error)\b', line)})
        frames = [m[1] for line in server.history if (m := re.search(
            r'^at ((?:net\.minecraft(?:forge)?\.|net\.neoforged\.|epochcraft\.cn\.qlogin\.)'
            r'[A-Za-z0-9_$.]+\([A-Za-z0-9_$.]+\.java:\d+\))', line))]
        print('Server exception types:', types, 'frames:', frames[-10:], flush=True)
        if proxy:
            categories = ('ViaBackwards', 'viabackwards', 'viaversion', 'ERROR', 'WARN', 'Exception',
                          'Could not load', 'protocol', 'incompatible', 'outdated', 'disconnect', 'failed',
                          'timed out', 'Unknown packet', 'Decoder', 'Encoder', 'translation', 'Invalid',
                          'client version', 'server version', 'Configuration', 'not supported', 'unexpectedly',
                          'Unable to connect', 'registry', 'Failed to handle', 'mapping', 'disconnected by')
            print('Proxy observations:', {k: sum(k in line for line in proxy.history) for k in categories
                                         if any(k in line for line in proxy.history)}, flush=True)
            print('Proxy exception types:', sorted({t for line in proxy.history for t in
                  re.findall(r'\b[A-Za-z]+(?:Exception|Error)\b', line)}))
        for line in server.history:
            if 'QCHECK FAIL' in line:
                print('Fixture:', re.sub('[^a-zA-Z =]', '', line.split('QCHECK FAIL')[-1])[:100])
        raise
    finally:
        if client:
            client.stop('quit', 8)
        if proxy:
            proxy.stop('shutdown', 35)
        server.stop('stop', 80)


def plugin_actions(server, client, who, locked):
    def inspect(action):
        server.send('qworld ' + who + ' ' + action)
        output = server.wait('QCHECK ').split('QCHECK ')[-1].strip()
        if output.startswith('FAIL'):
            raise AssertionError('Paper world check failed: ' + action)
        return output
    lock = str(locked).lower()
    inside = str(not locked).lower()
    for _ in range(45):
        if inspect('ready') == 'tracked=true player=true loaded=true':
            break
        time.sleep(.3)
    else:
        raise RuntimeError('No tracked test entity')
    assert inspect('state') == 'state locked=' + lock + ' riding=false'
    assert inspect('conflict') == 'PASS conflict locked=' + lock
    if locked:
        client.wait('^BLOCKED$')
    for kind in ('cart', 'boat', 'horse'):
        assert inspect(kind) == 'PASS ' + kind + ' locked=' + lock + ' mounted=' + inside
        time.sleep(.25)
    assert inspect('state') == 'state locked=' + lock + ' riding=false'


def mod_mount(server, client, who, kind, locked, retries=2):
    legacy = MC == '1.12.2'
    entity = 'oak_boat' if kind == 'boat' and version(MC) >= (1, 21, 2) else kind
    prefix = ('execute ' + who + ' ~ ~ ~ ') if legacy else ('execute at ' + who + ' run ')
    server.send(prefix + 'summon minecraft:' + entity +
                ' ~1 ~ ~ {Tags:["qtest"],NoAI:1b,NoGravity:1b,Tame:1b,Age:0,Silent:1b}')
    server.wait('Summoned|summoned|Object successfully|successfully created')
    time.sleep(.7)
    if TRANSLATED:
        server.send('ride ' + who + ' mount @e[tag=qtest,limit=1]')
        time.sleep(.4)
    else:
        expected = 'OFF' if locked else 'ON'
        result = client.expect('mount ' + kind, (expected, 'MISSING') if retries else expected)
        if result == 'MISSING':
            # Only repeat a fixture the client never observed. A wrong mount result always fails.
            server.send('kill @e[tag=qtest]')
            time.sleep(1.5)
            return mod_mount(server, client, who, kind, locked, retries - 1)
    time.sleep(.25)
    if version(MC) < (1, 19, 4):
        client.expect('riding', 'OFF' if locked else 'ON')
        return
    server.send('execute as ' + who + ' on vehicle run say CHECK_MOUNTED')
    server.send('say CHECK_COMPLETE')
    mounted = 'CHECK_MOUNTED' in server.wait('CHECK_MOUNTED|CHECK_COMPLETE')
    if mounted:
        server.wait('CHECK_COMPLETE')
    if mounted == locked:
        raise AssertionError('Unexpected host mount state for ' + kind)


def clear_mount(server, client):
    if TRANSLATED:
        server.send('ride @a[limit=1] dismount')
    else:
        client.send('exitRide')
    time.sleep(.35)
    server.send('kill @e[tag=qtest]')
    time.sleep(.45)


def exercise(server, client, plugin, operator, ordinary, password, key, record):
    original, changed = secrets.token_hex(10), secrets.token_hex(10)
    def check(phase, who, locked):
        print('Checking', phase, flush=True)
        # Vanilla 1.12.2 can reserve /list for operators. Distinguish the host decision from QLogin.
        choices = ('HOST_DENIED', 'LIST') if MC == '1.12.2' and not plugin and who != operator else 'LIST'
        legacy_forge = MC == '1.12.2' and record['host'] == 'forge'
        # Forge can reject a command at its permission callback before the command event fires.
        rejected = ('BLOCKED', 'HOST_DENIED') if legacy_forge else 'BLOCKED'
        result = client.expect('/list', rejected if locked else choices)
        if not locked and who != operator:
            record['ordinary_list'] = result
        client.expect('/account status', rejected if locked else 'ACCOUNT')
        client.expect('/qlogin doctor', rejected if locked else ('DOCTOR' if who == operator else 'DENIED'))
        if not locked:
            client.expect('/account', 'MENU')
            client.expect('tab account', 'LITERALS')
            if who == operator:
                client.expect('tab qlogin', 'LITERALS')
        if plugin:
            plugin_actions(server, client, who, locked)
        else:
            for k in ('minecart', 'boat', 'horse'):
                mod_mount(server, client, who, k, locked)
                clear_mount(server, client)
        record['passed'].append(phase)

    def join(who):
        client.expect('connect ' + who, 'SPAWNED', 60)
        time.sleep(3.5 if MC in ('1.17.1', '1.18.2') else 1.4)

    def hold():
        if plugin:
            server.send('qworld ' + ordinary + ' hold')
            server.wait('QCHECK PASS hold locked=false mounted=true')
        else:
            mod_mount(server, client, ordinary, 'minecart', False)

    for _ in range(10):
        server.send('qlogin doctor')
        reply = server.wait('QLogin doctor|not ready|Unknown command|Authentication unavailable')
        if 'QLogin doctor' in reply:
            break
        time.sleep(1)
    assert 'db=readable' in reply and 'key=sample-ok' in reply
    server.send('loginmod status')
    server.wait('0 authenticated, 0 online')
    server.send('qlogin reload')
    server.wait('Configuration reloaded')
    record['passed'].append('console')
    join(ordinary)
    check('registration required', ordinary, True)
    client.expect('/register ' + original + ' ' + original, 'AUTH')
    check('registered', ordinary, False)
    client.expect('/account password ' + original + ' ' + changed, 'CHANGED')
    hold()
    client.expect('/account logout', 'LOGOUT')
    time.sleep(.65)
    client.expect('riding', 'OFF')
    if not plugin:
        clear_mount(server, client)
    check('logout', ordinary, True)
    client.expect('/l ' + changed, 'AUTH')
    hold()
    client.expect('disconnect', 'ENDED')
    time.sleep(4 if TRANSLATED else 2)
    join(ordinary)
    client.expect('riding', 'OFF')
    if not plugin:
        clear_mount(server, client)
    check('reconnect from cart', ordinary, True)
    client.expect('/login ' + changed, 'AUTH')
    client.expect('/cpw ' + changed + ' ' + original, 'CHANGED')
    client.expect('/logout', 'LOGOUT')
    client.expect('/log ' + original, 'AUTH')
    client.expect('disconnect', 'ENDED')
    time.sleep(4 if TRANSLATED else .8)
    join(operator)
    server.send('op ' + operator)
    time.sleep(.8)
    client.expect('/login ' + password, 'FACTOR')
    check('operator awaiting TOTP', operator, True)
    mac = hmac.digest(key, struct.pack('>Q', int(time.time() / 30)), 'sha1')
    offset = mac[-1] & 15
    code = (int.from_bytes(mac[offset:offset+4], 'big') & 0x7fffffff) % 1000000
    client.expect('/login %06d' % code, 'AUTH')
    check('operator verified', operator, False)
    client.expect('/loginmod doctor', 'DOCTOR')
    client.expect('/qlogin reset ' + ordinary + ' QLogin_Test_Marker', 'CONSOLE')
    client.expect('disconnect', 'ENDED')
    if plugin:
        record['world_breaks'] = sum('CHECKED world break' in line for line in server.history)
        assert record['world_breaks'] == (0 if MC == '1.12.2' else 6)
        if MC == '1.12.2':
            assert sum('CHECKED dispatch only' in line for line in server.history) == 6
        assert not any('QCHECK command marker visible' in line for line in server.history)
    record['completions'] = 3
    record['mounts'] = 18
    return [original, changed, password, 'QLogin_Test_Marker']


def main(host):
    if os.getenv('GITHUB_ACTIONS') != 'true' or os.getenv('QLOGIN_LOOPBACK_EULA') != 'accepted':
        raise RuntimeError('This job is limited to the EULA-approved GitHub Actions environment')
    if host not in ('paper', 'leaf', 'fabric', 'quilt', 'forge', 'neoforge'):
        raise ValueError('Unexpected test host')
    jar, = (ROOT / 'build/loopback').glob('*.jar')
    record = dict(minecraft=MC, host=host, java=java_level(MC), **profile(host, MC),
                  file=jar.name, sha256=digest(jar), passed=[], run=os.environ['GITHUB_RUN_ID'],
                  commit=os.environ['GITHUB_SHA'])
    with tempfile.TemporaryDirectory(prefix='qlogin-') as temp:
        folder = Path(temp)
        operator = 'QTest' + secrets.token_hex(3)
        ordinary = 'QTest' + secrets.token_hex(3)
        while ordinary == operator:
            ordinary = 'QTest' + secrets.token_hex(3)
        password, key = secrets.token_hex(10), secrets.token_bytes(20)
        start, installed, build = setup(folder, host, jar, operator, ordinary, password, key)
        record['build'] = build
        print('Starting isolated world', host, build, flush=True)
        with running(folder, start) as (server, client, proxy):
            plugin = host in ('paper', 'leaf')
            markers = exercise(server, client, plugin, operator, ordinary, password, key, record)
            print('Checking private operator reset', flush=True)
            time.sleep(4 if TRANSLATED else 1.1)
            client.expect('connect ' + operator, 'SPAWNED', 60)
            time.sleep(1.1)
            client.expect('/login ' + password, 'FACTOR')
            directory = folder / ('plugins/QLoginPaper' if plugin else 'config/loginmod')
            replacement = private_reset(server, client, jar, directory, operator)
        assert digest(installed) == record['sha256']
        assert len(record['passed']) == 7
        # Record the boundary separately. A host may log an incoming player command before the plugin.
        streams = ['\n'.join(server.history)]
        streams.extend(f.read_text(errors='replace') for f in (folder / 'logs').glob('*.log'))
        if proxy:
            trace = ['\n'.join(proxy.history)]
            trace.extend(f.read_text(errors='replace') for f in (folder / 'proxy/logs').glob('*.log'))
            record['proxy_logged_player_arguments'] = any(m in s for s in trace for m in markers[:3])
            if record['proxy_logged_player_arguments'] or any(replacement in s for s in trace):
                raise AssertionError('Unexpected player input in test proxy log')
        if any(replacement in s for s in streams):
            raise AssertionError('Unexpected private reset input in a host log')
        record['private_reset'] = 'hidden input, no log match, connection ended'
        record['host_logged_player_arguments'] = any(m in s for s in streams for m in markers[:3])
        record['host_logged_rejected_marker'] = any(markers[-1] in s for s in streams)
        if any('Password reset operator=' in line and any(m in line for m in markers)
               for text in streams for line in text.splitlines()):
            raise AssertionError('Unexpected argument in QLogin audit')
        record['result'] = 'pass'
    out = ROOT / 'build/observations'
    out.mkdir(exist_ok=True)
    (out / (host + '-' + MC + '.json')).write_text(json.dumps(record, indent=2) + '\n')
    print(json.dumps(record), flush=True)


if __name__ == '__main__':
    main(sys.argv[1])
