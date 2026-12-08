#!/usr/bin/env python3
"""Compare full PBF transfer for alternative Polish coverage areas, offline. Planning only."""
import argparse
import hashlib
import json
import math
from pathlib import Path

from shapely.geometry import box, shape
from shapely.ops import unary_union
from shapely.prepared import prep

ROOT = Path(__file__).resolve().parents[2]
PLANS = ROOT / 'tools/road_packs/plans'
BORDERS = ROOT / 'app/src/main/assets/borders'
POLAND_AND_NEIGHBOURS = {'poland', 'germany', 'czech-republic', 'slovakia', 'lithuania'}


def rectangle(bounds):
    south, west, north, east = bounds
    return box(west, south, east, north)


def tile_box(x, y):
    return box(x / 4 - 180, y / 4 - 90, (x + 1) / 4 - 180, (y + 1) / 4 - 90)


def border_tile_ids(poland, rings):
    # Match the positive-area cells and global tile numbering used by the road packs.
    if rings < 0:
        raise ValueError('Negative number of border rings')
    west, south, east, north = poland.bounds
    prepared = prep(poland)
    cells = set()
    for x in range(math.floor((west + 180) * 4), math.ceil((east + 180) * 4)):
        for y in range(math.floor((south + 90) * 4), math.ceil((north + 90) * 4)):
            cell = tile_box(x, y)
            if prepared.intersects(cell) and not prepared.touches(cell):
                for dx in range(-rings, rings + 1):
                    for dy in range(-rings, rings + 1):
                        cells.add((x + dx, y + dy))
    return cells


def border_tiles(poland, rings):
    return unary_union([tile_box(x, y) for x, y in border_tile_ids(poland, rings)])


def source_country(features, identifier):
    while identifier in features:
        if identifier in POLAND_AND_NEIGHBOURS:
            return identifier
        identifier = features[identifier]['properties'].get('parent')
    return None


def compare(index, grid, reviewed, borders):
    features = {f['properties']['id']: f for f in index['features']}
    footprints = {s['id']: shape(features[s['id']]['geometry']) for s in reviewed['sources']}
    countries = {key: source_country(features, key) for key in footprints}
    region_ids = {key for region in grid['regions'] for key in region['packIds']}
    regions = unary_union([rectangle(p['bounds']) for p in grid['packs'] if p['id'] in region_ids])
    if grid['requiredSourceBounds'] != reviewed['bounds']:
        raise ValueError('Grid and reviewed source bounds differ')
    scenarios = [
        (f"Full grid ({len(grid['packs'])} packs)", rectangle(reviewed['bounds']), False),
        (f'Province selections ({len(region_ids)} packs)', regions, False),
    ]
    pl = shape({'type': 'MultiPolygon', 'coordinates': borders['countries'][0]['polygons']})
    if borders['countries'][0]['code'] != 'PL':
        raise ValueError('Expected the Polish boundary asset')
    if {s['snapshotTimestamp'] for s in reviewed['sources']} != {borders['snapshot']}:
        raise ValueError('Source and border snapshots differ')
    for rings in (1, 2):
        scenarios.append((f'PL + {rings} tile ring(s), four Schengen neighbours', border_tiles(pl, rings), True))
    for label, area, neighbours_only in scenarios:
        sources = [s for s in reviewed['sources'] if (not neighbours_only or countries[s['id']])
                   and footprints[s['id']].intersects(area)]
        yield label, sources


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('index', type=Path, help='Geofabrik index-v1.json used for this grid plan')
    parser.add_argument('--grid', type=Path, default=PLANS / 'poland-grid-v1.json')
    parser.add_argument('--sources', type=Path, default=PLANS / 'geofabrik-sources-2026-11-30.json')
    parser.add_argument('--border', type=Path, default=BORDERS / 'pl.boundaries.json')
    args = parser.parse_args()
    grid = json.loads(args.grid.read_bytes())
    raw_index = args.index.read_bytes()
    if hashlib.sha256(raw_index).hexdigest() != grid['sourceIndex']['sha256']:
        parser.error('The index does not match the SHA-256 recorded in the grid plan')
    for label, sources in compare(json.loads(raw_index), grid, json.loads(args.sources.read_bytes()),
                                  json.loads(args.border.read_bytes())):
        size = sum(s['bytes'] for s in sources)
        print(f'{label}: {len(sources)} sources, {size:,} bytes ({size / 1e9:.2f} GB)')
        print('  ' + ', '.join(s['id'] for s in sources))


if __name__ == '__main__':
    main()
