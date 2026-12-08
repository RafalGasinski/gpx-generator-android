#!/usr/bin/env python3
"""Compare road IDs, geometry and routing attributes inside each published edge mask."""
import argparse
import json
from pathlib import Path
from zipfile import ZipFile

from shapely.geometry import LineString
from shapely.ops import unary_union
from shapely.prepared import prep

from build_test_release import read_tile
from compare_coverage import rectangle


def differences(reference, candidate, areas):
    """Report differences touching the certified area in either version of a way."""
    mask = prep(unary_union([rectangle(area) for area in areas]))
    old = {way: (tags, points) for way, tags, points in read_tile(reference)}
    new = {way: (tags, points) for way, tags, points in read_tile(candidate)}
    for way in old.keys() | new.keys():
        if old.get(way) == new.get(way):
            continue
        for record in (old.get(way), new.get(way)):
            if record and mask.intersects(LineString([(lon / 1e7, lat / 1e7) for _, lat, lon in record[1]])):
                yield way
                break


def check(reference, release, plan):
    catalog = json.loads((release/'catalog/regions.json').read_bytes())
    packs = {p['id']: p for p in catalog['packs']}
    checked = 0
    mismatches = []
    with ZipFile(reference) as parent:
        origin = json.loads(parent.read('manifest.json'))
        reference_tiles = {t['path']: t for t in origin['tiles']}
        for edge in plan['edgeTiles']:
            x, y = edge['tile']
            pack = packs[f'pl-x{x:04d}-y{y:04d}-s01']
            tile = f'tiles/{x}_{y}.bin'
            with ZipFile(release/pack['path']) as child:
                meta = json.loads(child.read('manifest.json'))
                timestamps = {s['osmTimestamp'] for s in origin['sources'] + meta['sources']}
                if timestamps != {plan['snapshot']}:
                    raise ValueError('Different source snapshots')
                coverage = [[a[k] for k in ('minLat', 'minLon', 'maxLat', 'maxLon')] for a in meta['coverage']]
                if pack['coverage'] != meta['coverage'] or coverage != edge['rectangles']:
                    raise ValueError(f'Published coverage differs from plan for {tile}')
                old = parent.read(tile)
                new = child.read(tile)
                checked += reference_tiles[tile]['ways']
                if old != new:
                    mismatches.extend((tile, way) for way in differences(old, new, coverage))
    print(f"{len(plan['edgeTiles'])} edge tiles, {checked} reference way records, "
          f"{len(mismatches)} differences inside declared coverage")
    if mismatches:
        raise ValueError(f'First mismatching roads: {mismatches[:20]}')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('reference', type=Path)
    parser.add_argument('release', type=Path)
    parser.add_argument('coverage', type=Path)
    args = parser.parse_args()
    check(args.reference, args.release, json.loads(args.coverage.read_bytes()))
