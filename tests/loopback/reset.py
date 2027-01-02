"""Exercise the packaged console helper on a private terminal with a disposable test account."""
import os
import pty
import secrets
import select
import subprocess
import termios
import time

from hosts import HOST_JAVA


def private_reset(server, client, jar, directory, name):
    if not name.startswith('QTest') or not directory.is_dir():
        raise ValueError('Only a temporary test login may be reset')
    server.send('qlogin reset ' + name)
    server.wait('Pending for ')
    password = secrets.token_hex(12)
    master, slave = pty.openpty()
    try:
        with subprocess.Popen([HOST_JAVA, '-cp', jar, 'epochcraft.cn.qlogin.PasswordReset', directory, name],
                              stdin=slave, stdout=slave, stderr=slave, close_fds=True) as helper:
            transcript = bytearray()
            try:
                for prompt in (b'New password', b'Confirm password', b'Prepared.'):
                    end = time.monotonic() + 30
                    while prompt not in transcript:
                        if time.monotonic() >= end or helper.poll() is not None and not select.select([master], [], [], .1)[0]:
                            raise RuntimeError('No expected console prompt')
                        if select.select([master], [], [], .2)[0]:
                            transcript.extend(os.read(master, 2048))
                    if prompt != b'Prepared.':
                        while termios.tcgetattr(slave)[3] & termios.ECHO:
                            if time.monotonic() >= end:
                                raise RuntimeError('Terminal echo is enabled')
                            time.sleep(.01)
                        os.write(master, (password + '\n').encode('ascii'))
                if helper.wait(10) or password.encode('ascii') in transcript:
                    raise RuntimeError('Console reset was not private')
            finally:
                if helper.poll() is None:
                    helper.kill()
    finally:
        os.close(master)
        os.close(slave)
    server.send('qlogin resetpassword ' + name)
    server.wait('Reset password for ')
    client.wait('^ENDED$', 20)
    if (directory / '.qlogin-reset-request').exists() or (directory / '.qlogin-reset-response').exists():
        raise RuntimeError('Reset state was not consumed')
    for _ in range(12):
        server.send('qlogin status')
        if '0 authenticated, 0 online' in server.wait('authenticated, .* online'):
            break
        time.sleep(.25)
    else:
        raise AssertionError('Previous connection is still present')
    # The new value must never be sent in chat or a command. Its verification is covered in core tests.
    return password
