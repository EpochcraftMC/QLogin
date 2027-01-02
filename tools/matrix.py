"""Expand published Minecraft + loader pairs and allow focused workflow reruns."""
import json
import os
from build import INDEX, java_level
from world_manifest import GAMES, MIDDLE

mc = os.getenv('MC', '') or 'all'
loader = os.getenv('LOADER', '') or 'all'
sample = {'1.12.2', '1.13.2', '1.14.4', '1.16.5', '1.17.1', '1.18.2',
          '1.19.4', '1.20.2', '1.21.1', '1.21.11', '26.4.1'}
matrix = [{'mc': v, 'loader': platform, 'java': java_level(v)} for v, loaders in INDEX.items()
          for platform in loaders if (mc in ('all', v) or mc == 'sample' and v in sample
          or mc == 'worlds' and v in GAMES and v not in MIDDLE or mc == 'middle' and v in MIDDLE)
          and loader in ('all', platform)]
if not matrix:
    raise SystemExit('No matching Minecraft/loader pair in versions.json')
print(json.dumps({'include':matrix}, separators=(',',':')))
