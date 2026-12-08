#!/usr/bin/env python3
"""Build the border pilot from a verified grid and local dated PBFs."""
import argparse
import fcntl
import hashlib
import json
import os
from pathlib import Path

from build_production import stage_sources, reserve
from build_grid_release import catalog_from_parent
from plan_border_coverage import PLANS, release_grid


def stage(plan, work, sources, *, download_missing=False):
    if plan['kind'] != 'border-coverage-plan' or plan['tileDegrees'] != .25:
        raise ValueError('Expected a quarter-degree border coverage plan')
    cells = plan['fullSourceTiles'] + plan['partialSourceTiles']
    bounds = [min(y for x,y in cells)/4-90, min(x for x,y in cells)/4-180,
              (1+max(y for x,y in cells))/4-90, (1+max(x for x,y in cells))/4-180]
    reviewed = dict(bounds=bounds, sources=plan['sources'])
    stamp = work/'staging.sha256'
    fingerprint = hashlib.sha256(json.dumps(reviewed, sort_keys=True).encode()).hexdigest()
    if stamp.exists() and stamp.read_text() != fingerprint:
        raise ValueError('Use a separate work directory for different source data or bounds')
    if not stamp.exists() and (work/'roads.sqlite').exists():
        raise ValueError('Staging database without matching input fingerprint')
    stamp.write_text(fingerprint)
    return stage_sources(reviewed, work, sources, download_missing=download_missing)


def build(plan, sources, work, regions, *, output=None, release=None, download_missing=False):
    work.mkdir(parents=True, exist_ok=True)
    with (work/'build.lock').open('a') as lock:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        if output:
            grid = release_grid(plan, regions)
            if (output/'releases'/release).exists():
                raise ValueError('Existing immutable release; choose a fresh release ID')
        # Different builds can share the PBF directory. Keep inputs stable from
        # checksum validation through the last read, including optional resumed downloads.
        if download_missing:
            sources.mkdir(parents=True, exist_ok=True)
        descriptor = os.open(sources, os.O_RDONLY | os.O_DIRECTORY)
        try:
            mode = fcntl.LOCK_EX if download_missing else fcntl.LOCK_SH
            fcntl.flock(descriptor, mode | fcntl.LOCK_NB)
            builder, metadata = stage(plan, work, sources, download_missing=download_missing)
        finally:
            os.close(descriptor)
        try:
            print('Staged', builder.count, 'unique ways from', len(metadata), 'local PBFs')
            if output:
                reserve(work)
                store = work/'border-tiles.zip'
                builder.write(store, 'Polska i pas przygraniczny', metadata, grid=grid)
                catalog = catalog_from_parent(store, grid, output, release)
                print('Built', len(catalog['packs']), 'packs,', sum(p['sizeBytes'] for p in catalog['packs']), 'bytes', flush=True)
        finally:
            builder.close()


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('coverage', type=Path)
    parser.add_argument('sources', type=Path)
    parser.add_argument('work', type=Path)
    parser.add_argument('--download-missing', action='store_true',
                        help='Fetch missing or invalid reviewed PBFs into the source directory')
    parser.add_argument('--output', type=Path, help='Build a local release after staging')
    parser.add_argument('--release', help='Immutable release ID')
    parser.add_argument('--regions', type=Path, default=PLANS/'poland-grid-v1.json')
    args = parser.parse_args()
    if bool(args.output) != bool(args.release):
        parser.error('--output and --release must be used together')
    build(json.loads(args.coverage.read_bytes()), args.sources, args.work,
          json.loads(args.regions.read_bytes())['regions'] if args.output else [],
          output=args.output, release=args.release, download_missing=args.download_missing)
