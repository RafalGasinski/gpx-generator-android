#!/usr/bin/env python3
"""Build and validate a local Polish road-pack release, or recheck an existing bundle."""
import argparse
import json
from pathlib import Path
import re
import subprocess
import tempfile
from zipfile import BadZipFile, ZipFile

ROOT = Path(__file__).resolve().parents[2]
PRODUCTION = ROOT / '.artifacts/production'
PLANS = ROOT / 'tools/road_packs/plans'
ID = re.compile(r'[a-z0-9][a-z0-9-]{0,79}')


def verify_bundle(bundle, expected_release=None, expected_sources=None):
    """Check the distribution layout, then let the Android reader verify bytes and route."""
    catalog = json.loads((bundle / 'catalog/regions.json').read_bytes())
    release = catalog['release']
    if not ID.fullmatch(release) or (expected_release is not None and release != expected_release):
        raise ValueError(f'Unexpected release ID: {release}')
    files = set()
    for pack in catalog['packs']:
        if not ID.fullmatch(pack['id']):
            raise ValueError(f"Invalid pack ID: {pack['id']}")
        path = f"releases/{release}/{pack['id']}.gpxroads"
        if pack['path'] != path or path in files:
            raise ValueError(f'Unexpected or duplicate pack path: {path}')
        files.add(path)
    if not files:
        raise ValueError('Empty release')
    directory = bundle / 'releases' / release
    actual = {p.relative_to(bundle).as_posix() for p in directory.glob('*.gpxroads') if p.is_file()}
    if actual != files:
        raise ValueError(f'Pack list mismatch. Missing: {sorted(files-actual)}, extra: {sorted(actual-files)}')

    if expected_sources is not None:
        required = {(s['url'], s['snapshotTimestamp']) for s in expected_sources}
        for path in files:
            with ZipFile(bundle / path) as archive:
                manifest = json.loads(archive.read('manifest.json'))
            if {(s['url'], s['osmTimestamp']) for s in manifest['sources']} != required:
                raise ValueError(f'Existing {release} uses different OSM inputs: {path}')

    print(f'Verifying {release} with the Android reader and offline routing test…', flush=True)
    subprocess.run([str(ROOT/'gradlew'), ':app:checkProductionRoadRouting',
                    f'-ProadPackCheckRoot={bundle.resolve()}', '--offline', '--max-workers=1'],
                   cwd=ROOT, check=True)
    print(f"Verified {len(files)} packs, {len(catalog['regions'])} regions, "
          f"{sum(p['sizeBytes'] for p in catalog['packs']):,} bytes.", flush=True)


def build_release(args):
    if not ID.fullmatch(args.release):
        raise ValueError('Release ID must use 1–80 lowercase letters, digits or hyphens and start with a letter or digit')
    target = args.output / args.release
    if target.exists() or target.is_symlink():
        raise ValueError(f'Release already exists: {target}. Use verify to recheck it or choose another ID.')

    from plan_border_coverage import make_plan

    print('Planning Polish coverage and the border tiles…', flush=True)
    plan = make_plan(args.index, args.grid, args.source_plan, args.borders, 2, include_edges=True)
    print(f"Snapshot {plan['snapshot']}, {len(plan['sources'])} PBFs, {plan['sourceBytes']:,} input bytes.", flush=True)
    regions = json.loads(args.grid.read_bytes())['regions']
    finish_release(args.output, args.release, args.sources, args.work, plan, regions, args.download_missing)


def finish_release(output, release, sources, work, plan, regions, download_missing):
    from build_border_release import build
    target = output / release
    work = work or PRODUCTION / 'local-release-work' / plan['snapshot'][:10]
    output.mkdir(parents=True, exist_ok=True)
    # Stage on the destination filesystem. A failed validation cannot expose a ready catalog.
    with tempfile.TemporaryDirectory(prefix=f'.staging-{release}-', dir=output) as tmp:
        staged = Path(tmp) / 'bundle'
        build(plan, sources, work, regions, output=staged, release=release, download_missing=download_missing)
        verify_bundle(staged, release)
        staged.rename(target)
    print(f'Ready: {target.resolve()}', flush=True)


def update_release(args):
    from datetime import datetime
    from latest_geofabrik import latest_plan

    plan, regions = latest_plan(ROOT/'app/src/main/assets/borders')
    date = datetime.strptime(plan['snapshot'], '%Y-%m-%dT%H:%M:%SZ').date().isoformat()
    release = f'pl-{date}'
    print(f"OSM roads: {plan['snapshot']}. App boundaries: {plan['borderSnapshot']}. "
          f"{len(plan['sources'])} PBFs, {plan['sourceBytes']:,} bytes in a full download.", flush=True)
    if args.check_only:
        return
    target = args.output / release
    if target.exists() or target.is_symlink():
        verify_bundle(target, release, plan['sources'])
        print(f'Local release already exists: {target.resolve()}', flush=True)
        return
    cache = PRODUCTION / 'updates' / date
    finish_release(args.output, release, cache/'sources', cache/'work', plan, regions, True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest='command', required=True)
    build = commands.add_parser('build', help='Plan, build, validate and finalize an immutable local bundle')
    build.add_argument('release', help='Immutable release ID, e.g. pl-2026-11-30-r1')
    build.add_argument('--index', type=Path, default=PRODUCTION/'geofabrik-index-grid-v1.json')
    build.add_argument('--grid', type=Path, default=PLANS/'poland-grid-v1.json')
    build.add_argument('--source-plan', type=Path, default=PLANS/'geofabrik-sources-2026-11-30.json')
    build.add_argument('--borders', type=Path, default=ROOT/'app/src/main/assets/borders')
    build.add_argument('--sources', type=Path, default=PRODUCTION/'work/sources', help='Directory containing dated PBF inputs')
    build.add_argument('--work', type=Path, help='Reusable SQLite staging directory for matching inputs')
    build.add_argument('--output', type=Path, default=ROOT/'paczki-testowe/wydania-lokalne',
                       help='Parent directory for finished bundles')
    build.add_argument('--download-missing', action='store_true', help='Allow downloading missing PBFs from the reviewed plan')
    update = commands.add_parser('update', help='Build the latest common Geofabrik snapshot from the internet')
    update.add_argument('--check-only', action='store_true', help='Check dates, size and coverage using metadata only')
    update.add_argument('--output', type=Path, default=ROOT/'paczki-testowe/wydania-lokalne')
    verify = commands.add_parser('verify', help='Check a finished bundle without rebuilding or accessing PBFs')
    verify.add_argument('bundle', type=Path, help='Directory containing catalog/ and releases/')
    args = parser.parse_args()
    try:
        if args.command == 'build':
            build_release(args)
        elif args.command == 'update':
            update_release(args)
        else:
            verify_bundle(args.bundle)
    except (OSError, ValueError, KeyError, TypeError, BadZipFile, subprocess.CalledProcessError) as error:
        parser.exit(1, f'Release failed: {error}\n')


if __name__ == '__main__':
    main()
