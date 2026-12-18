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
    parser.add_argument('--check-available', action='store_true',
                        help='when Quick Shulker is unavailable, test only the supported optional client stack')
    args = parser.parse_args()
    row = matrix['games'][args.game]
    family = links['games'][args.game]
    no_quick = 'quickshulker' in links.get('unavailable', {}).get(family, [])
    jei = fixtures['games'][args.game]
    no_jei = 'jei' in fixtures.get('unavailable', {}).get(args.game, [])
    if bool(jei) == no_jei:
        parser.error('JEI availability disagrees with the pinned fixture list')
    if (no_quick or no_jei) and not args.check_available:
        parser.error(f'{args.game}: full preparation report requires compatible Quick Shulker and JEI')
    with tempfile.TemporaryDirectory(prefix='stashroute-report-jars-') as tmp:
        def option(key, assets):
            path = fetch(key, assets[key], Path(tmp))[1][0]
            return ['--optional-mod', f"{assets[key]['id']}={path}"]
        smoke = ['bash', str(QA / 'release-smoke.sh'), '--mc', args.game,
                 '--jar', str(args.jar.resolve(strict=True)), '--baritone-jar', str(args.baritone_jar.resolve(strict=True)),
                 '--loader', matrix['loaderRecent'], '--fabric-api', row['apiRecent']]
        if no_quick:
            print(f'::warning::{args.game}: no Quick Shulker build; preparation report NOT tested', flush=True)
        else:
            quick = next(key for key in links['profiles'][family]['recent'] if links['assets'][key]['id'] == 'quickshulker')
            smoke.extend(['--preparation-report', *option(quick, links['assets'])])
        subprocess.run(smoke, check=True)
        if no_jei:
            print(f'::warning::{args.game}: no compatible JEI dependency stack; JEI NOT tested', flush=True)
            return
        for key in jei:
            smoke.extend(option(key, fixtures['assets']))
        subprocess.run(smoke, check=True)


if __name__ == '__main__':
    main()
