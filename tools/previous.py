"""Run the upgrade drill against the matching, checksum-pinned GitHub release artifact."""
import json
from pathlib import Path
import sys

from prepare import ROOT, LOCK, resolve
from upgrade_test import check


def previous(candidate):
    version = (ROOT / 'VERSION').read_text().strip()
    previous_name = candidate.name.replace(version, '1.2.1')
    hashes = json.loads((ROOT / 'tests/baseline-1.2.1.json').read_text())
    key = 'baseline/' + previous_name
    url = 'https://github.com/EpochcraftMC/QLogin/releases/download/1.2.1/' + previous_name
    LOCK[key] = (url, hashes[previous_name])
    return resolve(key)


if __name__ == '__main__':
    jar, = map(Path, sys.argv[1:])
    check(previous(jar), jar)
