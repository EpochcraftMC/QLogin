"""Expand published Minecraft + loader pairs and allow focused workflow reruns."""
import json
import os
from prepare import INDEX

mc = os.getenv('MC', '') or 'all'
loader = os.getenv('LOADER', '') or 'all'
matrix = [{'mc': v, 'loader': platform} for v, loaders in INDEX.items()
          for platform in loaders if mc in ('all', v) and loader in ('all', platform)]
if not matrix:
    raise SystemExit('No matching Minecraft/loader pair in versions.json')
print(json.dumps({'include':matrix}, separators=(',',':')))
