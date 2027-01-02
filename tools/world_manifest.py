"""Validate isolated world observations against this exact workflow and its packaged JARs."""
import json
import os
from pathlib import Path

from build import ROOT, RELEASE, INDEX, java_level
from prepare import LOCK, version

OBS = ROOT / 'build/observations'
HOSTS = json.loads((ROOT / 'tests/loopback/hosts.json').read_text())
STAGES = ['console', 'registration required', 'registered', 'logout', 'reconnect from cart',
          'operator awaiting TOTP', 'operator verified']
HEADERS = ['file', 'sha256', 'minecraft', 'host', 'build', 'java', 'client', 'route',
           'stages', 'ordinary_list', 'completions', 'mounts', 'mount_observation', 'world_breaks', 'private_reset', 'host_logged_player_arguments',
           'host_logged_rejected_marker', 'proxy_logged_player_arguments', 'result', 'ci_run']
MIDDLE = ('1.17.1', '1.18.2', '1.21.1')
GAMES = ('1.12.2', *MIDDLE, '1.21.11', '26.4.1')
PROXY = 'loopback Velocity 4.4.2 b1 + ViaVersion and ViaBackwards 5.13.2, no identity forwarding'


def targets(matrix):
    selected = {(row['mc'], row['loader']) for row in matrix['include']}
    for mc in GAMES:
        if not any(v == mc for v, _ in selected):
            continue
        for host in ('paper', 'leaf', *INDEX[mc]):
            if host in ('paper', 'leaf'):
                if host + '-' + mc not in HOSTS:
                    continue
            elif (mc, host) not in selected:
                continue
            yield dict(mc=mc, host=host, java=java_level(mc))


def profile(host, mc):
    proxy = mc.startswith('26.')
    if host in ('paper', 'leaf'):
        method = 'server passenger, player, position and inventory'
    elif version(mc) < (1, 19, 4):
        method = 'client mount and two passenger samples'
    elif proxy:
        method = 'server ride command and passenger query'
    else:
        method = 'client mount plus server passenger query'
    return dict(client='Mineflayer ' + ('26.1' if proxy else mc),
                route=PROXY if proxy else 'direct loopback', mount_observation=method)


def build_id(host, mc):
    if host in ('paper', 'leaf'):
        return HOSTS[host + '-' + mc][0].split('/')[-1]
    if host in ('fabric', 'quilt'):
        return LOCK['deps/' + host + '.jar'][0].split('/')[-2]
    return INDEX[mc][host]


def verified_worlds(hashes, paper, run):
    matrix = json.loads(os.environ['MATRIX'])
    selected = list(targets(matrix)) if os.environ['WORLD_CHECKS'] == 'success' else []
    expected = {t['host'] + '-' + t['mc'] for t in selected}
    if {path.stem for path in OBS.glob('*.json')} != expected:
        raise ValueError('Missing or unexpected world observations')
    names = {Path(name).name: sha for name, sha in hashes.items()}
    results, rows, plugin_checks = {}, [], []
    for target in selected:
        host, mc = target['host'], target['mc']
        obs = json.loads((OBS / (host + '-' + mc + '.json')).read_text())
        plugin = host in ('paper', 'leaf')
        jar = paper.name if plugin else f'QLogin-{RELEASE}-{host}-{mc}.jar'
        required = dict(file=jar, sha256=names[jar], minecraft=mc, host=host, build=build_id(host, mc),
                        java=target['java'], **profile(host, mc), passed=STAGES, mounts=18, completions=3,
                        private_reset='hidden input, no log match, connection ended',
                        run=os.environ['GITHUB_RUN_ID'], commit=os.environ['GITHUB_SHA'], result='pass')
        allowed = ('HOST_DENIED', 'LIST') if mc == '1.12.2' and not plugin else ('LIST',)
        if obs.get('ordinary_list') not in allowed:
            raise ValueError('Missing host permission decision for ' + host + ' ' + mc)
        if plugin:
            required['world_breaks'] = 0 if mc == '1.12.2' else 6
        if mc.startswith('26.'):
            required['proxy_logged_player_arguments'] = False
        for key, value in required.items():
            if obs.get(key) != value:
                raise ValueError('World observation mismatch for ' + host + ' / ' + mc + ' / ' + key)
        for key in ('host_logged_player_arguments', 'host_logged_rejected_marker'):
            if type(obs.get(key)) is not bool:
                raise ValueError('Missing log observation for ' + host)
        if plugin:
            plugin_checks.append(host.title() + ' ' + mc)
        else:
            results[jar] = 'pass'
        rows.append([jar, names[jar], mc, host, obs['build'], obs['java'], obs['client'], obs['route'],
                     ' | '.join(STAGES), obs['ordinary_list'], obs['completions'], obs['mounts'], obs['mount_observation'], obs.get('world_breaks', ''),
                     obs['private_reset'], obs['host_logged_player_arguments'], obs['host_logged_rejected_marker'],
                     obs.get('proxy_logged_player_arguments', ''), 'pass', run])
    if plugin_checks:
        results[paper.name] = 'pass on ' + ', '.join(plugin_checks) + ' only'
    return results, rows


if __name__ == '__main__':
    print(json.dumps(dict(include=list(targets(json.loads(os.environ['MATRIX'])))), separators=(',', ':')))
