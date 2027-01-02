"""Validate isolated world observations against this exact workflow and its packaged JARs."""
import json
import os
from pathlib import Path

from build import ROOT, RELEASE, INDEX
from prepare import LOCK

OBS = ROOT / 'build/observations'
HOSTS = json.loads((ROOT / 'tests/loopback/hosts.json').read_text())
STAGES = ['console', 'registration required', 'registered', 'logout', 'reconnect from cart',
          'operator awaiting TOTP', 'operator verified']
HEADERS = ['file', 'sha256', 'minecraft', 'host', 'build', 'java', 'client', 'route',
           'stages', 'mounts', 'world_breaks', 'private_reset', 'host_logged_player_arguments',
           'host_logged_rejected_marker', 'result', 'ci_run']


def build_id(host, mc):
    if host in ('paper', 'leaf'):
        return HOSTS[host + '-' + mc][0].split('/')[-1]
    if host in ('fabric', 'quilt'):
        return LOCK['deps/' + host + '.jar'][0].split('/')[-2]
    return INDEX[mc][host]


def verified_worlds(hashes, paper, run):
    enabled = os.environ['WORLD_CHECKS'] == 'success'
    expected = ['paper', 'leaf', 'fabric', 'quilt', 'forge', 'neoforge'] if enabled else []
    if {path.stem for path in OBS.glob('*.json')} != set(expected):
        raise ValueError('Missing or unexpected world observations')
    names = {Path(name).name: sha for name, sha in hashes.items()}
    results, rows = {}, []
    mc = '1.21.11'
    for host in expected:
        obs = json.loads((OBS / (host + '.json')).read_text())
        plugin = host in ('paper', 'leaf')
        jar = paper.name if plugin else f'QLogin-{RELEASE}-{host}-{mc}.jar'
        required = dict(file=jar, sha256=names[jar], minecraft=mc, host=host, build=build_id(host, mc),
                        java=21, client='Mineflayer ' + mc, passed=STAGES, mounts=18,
                        private_reset='hidden input, no log match, connection ended',
                        run=os.environ['GITHUB_RUN_ID'], commit=os.environ['GITHUB_SHA'], result='pass')
        if plugin:
            required['world_breaks'] = 6
        for key, value in required.items():
            if obs.get(key) != value:
                raise ValueError('World observation mismatch for ' + host + ' / ' + key)
        for key in ('host_logged_player_arguments', 'host_logged_rejected_marker'):
            if type(obs.get(key)) is not bool:
                raise ValueError('Missing log observation for ' + host)
        results[jar] = 'Paper + Leaf 1.21.11 only' if plugin else 'pass'
        rows.append([jar, names[jar], mc, host, obs['build'], obs['java'], obs['client'], 'direct loopback',
                     ' | '.join(STAGES), obs['mounts'], obs.get('world_breaks', ''), obs['private_reset'],
                     obs['host_logged_player_arguments'], obs['host_logged_rejected_marker'], 'pass', run])
    return results, rows
