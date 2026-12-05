#!/usr/bin/env python3
"""CI matrix and finished-jar checks. No Gradle cache or launcher profile required."""
import argparse
import json
from pathlib import Path
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parents[2]
MATRIX = json.loads((ROOT / 'gradle/compatibility.json').read_text())
MANIFEST = 'https://piston-meta.mojang.com/mc/game/version_manifest_v2.json'


def check_releases(manifest):
    expected = {v['id'] for v in manifest['versions']
                if v['type'] == 'release' and v['id'].startswith('26.')}
    configured = set(MATRIX['games'])
    if not expected or expected != configured:
        raise SystemExit(f'26.x release matrix mismatch: missing={sorted(expected-configured)}, '
                         f'not official={sorted(configured-expected)}; port and smoke-test before release')


def inspect(game, jar):
    line = MATRIX['games'][game]['line']
    row = MATRIX['games'][line]
    members = sorted(k for k, v in MATRIX['games'].items() if v['line'] == line)
    with zipfile.ZipFile(jar) as archive:
        mod = json.loads(archive.read('fabric.mod.json'))
        expected_name = f"stashroute-fabric-{mod['version']}+mc{line}.jar"
        if Path(jar).name != expected_name:
            raise SystemExit(f'{jar}: expected filename {expected_name}')
        deps = mod['depends']
        wanted = {'minecraft': members if len(members) > 1 else line, 'fabric-api': '>=' + row['api'].split('+')[0],
                  'baritone': '~' + row['baritone'], 'fabricloader': '>=' + row['loader'], 'java': '>=25'}
        if deps != wanted or mod['id'] != 'stashroute' or mod['environment'] != 'client':
            raise SystemExit(f'{jar}: unexpected installation metadata: {mod}')
        for name in mod['mixins']:
            config = json.loads(archive.read(name))
            for mixin in config.get('client', []) + config.get('mixins', []):
                archive.getinfo((config['package'] + '.' + mixin).replace('.', '/') + '.class')
        for classname in sum(mod['entrypoints'].values(), []):
            archive.getinfo(classname.replace('.', '/') + '.class')
        if any(p.startswith(('dev/stashroute/qa/', 'dev/stashroute/smoke/', 'baritone/', 'com/terraformersmc/', 'mezz/jei/')) for p in archive.namelist()):
            raise SystemExit(f'{jar}: bundled probe or third-party runtime')


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument('--ci', action='store_true', help='compare Mojang releases and print GitHub Actions matrix')
    group.add_argument('--inspect', nargs=2, metavar=('GAME', 'JAR'))
    args = parser.parse_args()
    if args.inspect:
        inspect(*args.inspect)
    else:
        with urllib.request.urlopen(MANIFEST, timeout=30) as stream:
            check_releases(json.load(stream))
        print(json.dumps({'include': [dict(game=k, loaderRecent=MATRIX['loaderRecent'], **v)
                                     for k, v in MATRIX['games'].items()]}))
