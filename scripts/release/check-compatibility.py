#!/usr/bin/env python3
"""CI matrix and finished-jar checks. No Gradle cache or launcher profile required."""
import argparse
import hashlib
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


def dependency_pins():
    """The family build uses a compile-only JEI jar. Exact clients use report-gate's fixtures."""
    fixtures = json.loads((ROOT / 'scripts/qa/jei-fixtures.json').read_text())
    bindings = json.loads((ROOT / 'scripts/compat-bindings/fixtures.json').read_text())
    if fixtures['games'].keys() != MATRIX['games'].keys():
        raise SystemExit('JEI fixtures do not cover exactly the configured releases')
    if bindings['games'].keys() != MATRIX['games'].keys():
        raise SystemExit('Binding fixtures do not cover exactly the configured releases')
    build = {game: row['jei'] for game, row in MATRIX['games'].items() if row['line'] == game}
    tested = {}
    for game, row in MATRIX['games'].items():
        keys = fixtures['games'][game]
        stack = {fixtures['assets'][key]['id']: key for key in keys}
        missing = 'jei' in fixtures.get('unavailable', {}).get(game, [])
        if len(keys) != len(stack) or (bool(keys) if missing else 'jei' not in stack):
            raise SystemExit(f'{game}: inconsistent JEI client fixtures')
        family = bindings['games'][game]
        quick = [k for k in bindings['profiles'][family]['recent'] if bindings['assets'][k]['id'] == 'quickshulker']
        unavailable = 'quickshulker' in bindings.get('unavailable', {}).get(family, [])
        if len(quick) != (0 if unavailable else 1):
            raise SystemExit(f'{game}: inconsistent Quick Shulker client fixtures')
        tested[game] = {**row, 'jei': None, **stack, 'quickshulker': quick[0] if quick else None}
    return {'compileOnlyJeiByLine': build, 'testedDependencyPins': {**MATRIX, 'games': tested}}


def check_metadata(version, directory):
    pins = dependency_pins()
    for platform in ('modrinth', 'curseforge'):
        path = ROOT / 'docs' / platform / f'metadata-{version}.json'
        data = json.loads(path.read_text())
        if data['platform'] != platform or data['version'] != version or any(data.get(k) != v for k, v in pins.items()):
            raise SystemExit(f'{path}: incorrect platform, version or dependency pins (see --pins)')
        release = f'https://github.com/csforganization/stash-route/releases/tag/v{version}'
        if data['githubRelease'] != release:
            raise SystemExit(f'{path}: wrong GitHub release')
        covered = []
        for asset in data['assets']:
            game = asset['gameVersions'][0]
            line = MATRIX['games'][game]['line']
            name = f'stashroute-fabric-{version}+mc{line}.jar'
            url = release.replace('/tag/', '/download/') + '/' + name.replace('+', '%2B')
            jar = Path(directory) / name
            inspect(game, jar)
            with zipfile.ZipFile(jar) as archive:
                deps = json.loads(archive.read('fabric.mod.json'))['depends']
            versions = deps['minecraft'] if isinstance(deps['minecraft'], list) else [deps['minecraft']]
            if (asset['file'] != name or asset['declaredFabricDependencies'] != deps or asset['gameVersions'] != versions
                    or asset['download'] != url or hashlib.sha256(jar.read_bytes()).hexdigest() != asset['sha256']):
                raise SystemExit(f'{path}: asset metadata differs from {jar}')
            covered.extend(versions)
        if sorted(covered) != sorted(MATRIX['games']):
            raise SystemExit(f'{path}: each exact release must appear once')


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
    group.add_argument('--pins', action='store_true', help='print build and client dependency fields for release metadata')
    group.add_argument('--check-metadata', nargs=2, metavar=('VERSION', 'JAR_DIR'),
                       help='compare both platform checklists to the current matrix, fixtures and finished jars')
    args = parser.parse_args()
    if args.inspect:
        inspect(*args.inspect)
    elif args.pins:
        print(json.dumps(dependency_pins(), indent=2))
    elif args.check_metadata:
        check_metadata(*args.check_metadata)
    else:
        with urllib.request.urlopen(MANIFEST, timeout=30) as stream:
            check_releases(json.load(stream))
        print(json.dumps({'include': [dict(game=k, loaderRecent=MATRIX['loaderRecent'], **v)
                                     for k, v in MATRIX['games'].items()]}))
