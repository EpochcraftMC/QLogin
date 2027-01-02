"""Isolated Java protocol translation for clients without direct support for 26.4.1."""
import re
import shutil
import tomllib
from zipfile import ZipFile

from hosts import HOST_JAVA, MC, PORT, resolve

CLIENT_PORT = 28544


def prepare_proxy(folder):
    if MC != '26.4.1':
        raise ValueError('Missing pinned target protocol')
    folder.mkdir()
    velocity = resolve('world/velocity.jar')
    with ZipFile(velocity) as z:
        entry, = [entry for entry in z.namelist() if entry.endswith('velocity.toml')]
        defaults = z.read(entry).decode()
    bind = '127.0.0.1:' + str(CLIENT_PORT)
    backend = '127.0.0.1:' + str(PORT)
    config = defaults.split('[servers]')[0] + (
        f'[servers]\nlobby = "{backend}"\ntry = ["lobby"]\n[forced-hosts]\n[advanced]'
    ) + defaults.split('[advanced]')[1]
    for key, value in {'bind': '"' + bind + '"', 'online-mode': 'false', 'force-key-authentication': 'false',
                       'enable-player-address-logging': 'false', 'login-ratelimit': '0',
                       'log-command-executions': 'false', 'log-player-connections': 'false',
                       'player-info-forwarding-mode': '"NONE"'}.items():
        config = re.sub('(?m)^' + key + ' = .*$', key + ' = ' + value, config)
    parsed = tomllib.loads(config)
    if (parsed['bind'] != bind or parsed['query']['enabled'] or parsed['online-mode'] or
            parsed['player-info-forwarding-mode'] != 'NONE' or parsed['advanced']['log-command-executions'] or
            parsed['servers'] != {'lobby': backend, 'try': ['lobby']}):
        raise RuntimeError('Loopback proxy configuration mismatch')
    (folder / 'velocity.toml').write_text(config)
    plugins = folder / 'plugins'
    for stats in ('bStats', 'bstats'):
        (plugins / stats).mkdir(parents=True, exist_ok=True)
        (plugins / stats / 'config.txt').write_text('enabled=false\n')
    for plugin in ('ViaVersion', 'ViaBackwards'):
        shutil.copyfile(resolve('world/' + plugin + '.jar'), plugins / (plugin + '.jar'))
    (plugins / 'viaversion').mkdir()
    with ZipFile(plugins / 'ViaVersion.jar') as z:
        via = z.read('assets/viaversion/config.yml').decode()
    via = via.replace('velocity-ping-interval: 60', 'velocity-ping-interval: -1').replace(
        'velocity-ping-save: true', 'velocity-ping-save: false').replace('check-for-updates: true',
        'check-for-updates: false').replace('velocity-servers: {}', 'velocity-servers:\n  default: 779\n  lobby: 779')
    if '  lobby: 779' not in via:
        raise ValueError('Check the ViaVersion game mapping')
    (plugins / 'viaversion/config.yml').write_text(via)
    return [HOST_JAVA, '-Xmx580m', '-XX:ActiveProcessorCount=2', '-Dterminal.jline=false',
            '-Dterminal.ansi=false', '-jar', velocity]
