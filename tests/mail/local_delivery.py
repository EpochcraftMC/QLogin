"""Exercise packaged SMTP against a disposable loopback fixture. No public relay or real mailbox."""
import base64
from concurrent.futures import ThreadPoolExecutor
from email import policy
from email.parser import BytesParser
import os
from pathlib import Path
import socket
import ssl
import subprocess
import sys
import tempfile

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parents[1] / 'tools'))
from prepare import JAVA, JAVAC, JAVA_HOME, resolve

SCENARIOS = [('TLS', 'plain'), ('STARTTLS', 'login'), ('TLS', 'mismatch'), ('STARTTLS', 'no-upgrade')]


def receive(listener, security, scenario, context):
    conn, address = listener.accept()
    assert address[0] == '127.0.0.1'
    conn.settimeout(12)

    def send(line):
        conn.sendall(line.encode('ascii') + b'\r\n')

    def read():
        line = bytearray()
        while len(line) < 4096:
            part = conn.recv(1)
            if not part:
                raise EOFError()
            line.extend(part)
            if line.endswith(b'\r\n'):
                return bytes(line[:-2])
        raise ValueError('Overlong fixture line')

    try:
        if security == 'STARTTLS':
            send('220 localhost')
            assert read() == b'EHLO localhost'
            if scenario == 'no-upgrade':
                send('250 localhost')
                assert conn.recv(1) == b''
                return
            send('250-localhost')
            send('250 STARTTLS')
            assert read() == b'STARTTLS'
            send('220 Begin TLS')
        try:
            conn = context.wrap_socket(conn, server_side=True)
        except (ssl.SSLError, ConnectionError):
            if scenario == 'mismatch':
                return
            raise
        assert scenario != 'mismatch'
        if security == 'TLS':
            send('220 localhost')
        assert read() == b'EHLO localhost'
        send('250-localhost')
        if scenario == 'plain':
            send('250 AUTH PLAIN')
            assert read() == b'AUTH PLAIN ' + base64.b64encode(b'\0fixture\0simulation')
        else:
            send('250 AUTH LOGIN')
            assert read() == b'AUTH LOGIN'
            send('334 VXNlcm5hbWU6')
            assert read() == base64.b64encode(b'fixture')
            send('334 UGFzc3dvcmQ6')
            assert read() == base64.b64encode(b'simulation')
        send('235 Accepted')
        assert read() == b'MAIL FROM:<noreply@example.invalid>'
        send('250 Ok')
        assert read() == b'RCPT TO:<player@example.invalid>'
        send('250 Ok')
        assert read() == b'DATA'
        send('354 Ready')
        message = BytesParser(policy=policy.default).parsebytes(b'\r\n'.join(iter(read, b'.')))
        assert message.get_content() == 'QLogin 临时测试 · sign-in'
        assert message['To'] == 'player@example.invalid'
        send('250 Accepted')
        assert read() == b'QUIT'
        send('221 Closing')
    finally:
        conn.close()


def run(package):
    if os.environ.get('GITHUB_ACTIONS') != 'true':
        raise RuntimeError('GitHub Actions only')
    with tempfile.TemporaryDirectory() as scratch:
        tmp = Path(scratch)

        def invoke(*args):
            subprocess.run(args, check=True, timeout=60, cwd=tmp, stdout=subprocess.DEVNULL,
                           env=dict(os.environ, QLOGIN_SYNTHETIC_MAIL='simulation'))

        invoke('openssl', 'req', '-x509', '-newkey', 'rsa:2048', '-sha256', '-nodes', '-days', '1',
               '-subj', '/CN=localhost', '-addext', 'subjectAltName=DNS:localhost',
               '-keyout', 'localhost.key', '-out', 'localhost.crt')
        invoke(JAVA_HOME / 'keytool', '-importcert', '-file', 'localhost.crt', '-keystore', 'test.jks',
               '-storetype', 'JKS', '-storepass', 'testing', '-alias', 'local', '-noprompt')
        tls = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        tls.load_cert_chain(tmp / 'localhost.crt', tmp / 'localhost.key')
        cp = os.pathsep.join(map(str, [tmp, package, resolve('deps/gson.jar')]))
        invoke(JAVAC, '-proc:none', '-encoding', 'UTF-8', '--release', '8', '-cp', cp, '-d', tmp,
               HERE / 'Delivery.java')
        for java in (Path(os.environ['JAVA8_HOME']) / 'bin/java', JAVA):
            for mode, scenario in SCENARIOS:
                with socket.socket() as listener, ThreadPoolExecutor(1) as pool:
                    listener.bind(('127.0.0.1', 0))
                    listener.settimeout(18)
                    listener.listen(1)
                    task = pool.submit(receive, listener, mode, scenario, tls)
                    invoke(java, '-Djava.net.preferIPv4Stack=true', '-Djavax.net.ssl.trustStore=test.jks',
                           '-Djavax.net.ssl.trustStorePassword=testing', '-Djavax.net.ssl.trustStoreType=JKS',
                           '-cp', cp, 'epochcraft.cn.qlogin.Delivery', scenario, str(listener.getsockname()[1]), mode)
                    task.result(timeout=30)
                    print('PASS SMTP loopback', 25 if java == JAVA else 8, package.name, mode, scenario, flush=True)


if __name__ == '__main__':
    jar, = sys.argv[1:]
    run(Path(jar).resolve())
