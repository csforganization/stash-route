#!/usr/bin/env python3
"""Exercise preparation with a real Quick Shulker server, both with and without JEI."""
import argparse
import json
from pathlib import Path
import runpy
import subprocess
import tempfile

QA = Path(__file__).resolve().parent
ROOT = QA.parent.parent


def main():
    matrix = json.loads((ROOT / 'gradle/compatibility.json').read_text())
    fixtures = json.loads((QA / 'jei-fixtures.json').read_text())
    bindings = ROOT / 'scripts/compat-bindings'
    links = json.loads((bindings / 'fixtures.json').read_text())
    fetch = runpy.run_path(str(bindings / 'check.py'))['fetch']
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--game', required=True, choices=matrix['games'])
    parser.add_argument('--jar', required=True, type=Path)
    parser.add_argument('--baritone-jar', required=True, type=Path)
    args = parser.parse_args()
    row = matrix['games'][args.game]
    quick = next(key for key in links['profiles'][links['games'][args.game]]['recent']
                 if links['assets'][key]['id'] == 'quickshulker')
    with tempfile.TemporaryDirectory(prefix='stashroute-report-jars-') as tmp:
        def option(key, assets):
            path = fetch(key, assets[key], Path(tmp))[1][0]
            return ['--optional-mod', f"{assets[key]['id']}={path}"]
        smoke = ['bash', str(QA / 'release-smoke.sh'), '--preparation-report', '--mc', args.game,
                 '--jar', str(args.jar.resolve(strict=True)), '--baritone-jar', str(args.baritone_jar.resolve(strict=True)),
                 '--loader', matrix['loaderRecent'], '--fabric-api', row['apiRecent'], *option(quick, links['assets'])]
        subprocess.run(smoke, check=True)
        for key in fixtures['games'][args.game]:
            smoke.extend(option(key, fixtures['assets']))
        subprocess.run(smoke, check=True)


if __name__ == '__main__':
    main()
