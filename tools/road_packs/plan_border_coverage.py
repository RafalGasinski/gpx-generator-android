#!/usr/bin/env python3
"""Plan the Polish border pilot from local metadata. Output is not a release catalog."""
import argparse
import hashlib
import json
from pathlib import Path

from shapely.geometry import shape
from shapely.ops import unary_union
from shapely.prepared import prep

from compare_coverage import BORDERS, PLANS, border_tile_ids, source_country, tile_box
from plan_poland import key
from edge_coverage import certified_rectangles

COUNTRIES = ('PL', 'DE', 'CZ', 'SK', 'LT')


def load_borders(directory, snapshot):
    manifest = json.loads((directory / 'manifest.json').read_bytes())
    entries = {item['code']: item for item in manifest['countries']}
    borders = {}
    for code in COUNTRIES:
        entry = entries[code]
        raw = (directory / entry['path']).read_bytes()
        if hashlib.sha256(raw).hexdigest() != entry['sha256']:
            raise ValueError(f'Boundary checksum mismatch for {code}')
        data = json.loads(raw)
        country, = data['countries']
        if data['snapshot'] != snapshot or country['code'] != code:
            raise ValueError(f'Boundary snapshot or country mismatch for {code}')
        borders[code] = shape({'type': 'MultiPolygon', 'coordinates': country['polygons']})
    return borders


def classify_cells(cells, territory, footprint):
    """The footprint must cover all eligible territory, including small holes between extracts."""
    allowed = prep(territory)
    sources = prep(footprint)
    full, partial = [], []
    for x, y in sorted(cells):
        cell = tile_box(x, y)
        if not allowed.intersects(cell) or allowed.touches(cell):
            continue
        if sources.covers(cell):
            full.append((x, y))
        elif sources.covers(territory.intersection(cell)):
            partial.append((x, y))
        else:
            raise ValueError(f'Source gap in routable territory at tile {x},{y}')
    return full, partial


def region_membership(regions, tiles, rings):
    # Preserve the existing shared 1-degree province selections. For tiles extending
    # beyond all selections, include them in the bordering provinces within the ring.
    owners = {}
    for region in regions:
        for pack in region['packIds']:
            owners.setdefault(pack, set()).add(region['id'])
    members = {region['id']: [] for region in regions}
    for x, y in sorted(tiles):
        owner = owners.get(key(x // 4 - 180, y // 4 - 90))
        if not owner:
            owner = set()
            for i in range(x - rings, x + rings + 1):
                for j in range(y - rings, y + rings + 1):
                    owner.update(owners.get(key(i // 4 - 180, j // 4 - 90), ()))
        if not owner:
            raise ValueError(f'Tile {x},{y} is unreachable from all province selections')
        for region in owner:
            members[region].append((x, y))
    if not all(members.values()):
        raise ValueError('Empty province selection')
    return members


def make_plan(index_file, grid_file, sources_file, borders_dir, rings, include_edges=False):
    grid = json.loads(grid_file.read_bytes())
    raw_index = index_file.read_bytes()
    if hashlib.sha256(raw_index).hexdigest() != grid['sourceIndex']['sha256']:
        raise ValueError('Geofabrik index does not match the grid plan')
    reviewed = json.loads(sources_file.read_bytes())
    snapshots = {s['snapshotTimestamp'] for s in reviewed['sources']}
    if len(snapshots) != 1 or reviewed['bounds'] != grid['requiredSourceBounds']:
        raise ValueError('Source snapshots or grid envelope differ')
    snapshot, = snapshots
    borders = load_borders(borders_dir, snapshot)
    features = {f['properties']['id']: f for f in json.loads(raw_index)['features']}
    return coverage_plan(grid, features, reviewed['sources'], borders, snapshot, rings, include_edges)


def coverage_plan(grid, features, candidates, borders, snapshot, rings, include_edges):
    cells = border_tile_ids(borders['PL'], rings)
    ring = unary_union([tile_box(x, y) for x, y in cells])
    sources, polygons = [], []
    for item in candidates:
        identifier = item['id']
        if source_country(features, identifier):
            polygon = shape(features[identifier]['geometry'])
            if polygon.intersects(ring):
                sources.append(item)
                polygons.append(polygon)
    territory = unary_union(list(borders.values()))
    footprint = unary_union(polygons)
    full, partial = classify_cells(cells, territory, footprint)
    plan = dict(kind='border-coverage-plan', snapshot=snapshot, tileDegrees=0.25, rings=rings,
                countries=COUNTRIES, sources=sources, sourceBytes=sum(s['bytes'] for s in sources),
                fullSourceTiles=full, partialSourceTiles=partial,
                regionTiles=region_membership(grid['regions'], full + partial, rings))
    if include_edges:
        plan['edgeTiles'] = [dict(tile=(x, y), rectangles=certified_rectangles(tile_box(x, y), territory, footprint))
                             for x, y in partial]
    return plan


def reference_grid(plan, regions):
    """Group full tiles into aligned 1°, 0.5° or 0.25° rectangles for a v2 trial.

    Only group tiles with identical province memberships, so installing a province
    still selects exactly its planned full tiles. Input for a complete reference parent.
    """
    full = set(map(tuple, plan['fullSourceTiles']))
    if not full.isdisjoint(map(tuple, plan['partialSourceTiles'])):
        raise ValueError('A partial tile cannot be included in the full reference grid')
    memberships = {tile: set() for tile in full}
    for region, tiles in plan['regionTiles'].items():
        for tile in map(tuple, tiles):
            if tile in full:
                memberships[tile].add(region)
    if not full or not all(memberships.values()):
        raise ValueError('Missing full tiles or province membership')
    packs = []
    selections = {r['id']: [] for r in regions}

    def add(x, y, side):
        cells = [(i, j) for i in range(x, x + side) for j in range(y, y + side)]
        owners = memberships.get(cells[0])
        if owners and all(memberships.get(cell) == owners for cell in cells):
            pack_id = f'pl-x{x:04d}-y{y:04d}-s{side:02d}'
            bounds = [y / 4 - 90, x / 4 - 180, (y + side) / 4 - 90, (x + side) / 4 - 180]
            packs.append(dict(id=pack_id, name=f'Drogi {bounds[0]}–{bounds[2]}°N, {bounds[1]}–{bounds[3]}°E',
                              bounds=bounds))
            for region in owners:
                selections[region].append(pack_id)
        elif side > 1 and any(cell in full for cell in cells):
            half = side // 2
            for i in (x, x + half):
                for j in (y, y + half):
                    add(i, j, half)

    for x, y in sorted({(x // 4 * 4, y // 4 * 4) for x, y in full}):
        add(x, y, 4)
    if not all(selections.values()) or len(packs) > 1000:
        raise ValueError('Reference grid cannot be used with the Android catalog')
    return dict(planVersion=1, packFormatVersion=2,
                requiredSourceBounds=[min(p['bounds'][0] for p in packs), min(p['bounds'][1] for p in packs),
                                      max(p['bounds'][2] for p in packs), max(p['bounds'][3] for p in packs)],
                packs=packs, regions=[dict(id=r['id'], name=r['name'], packIds=selections[r['id']]) for r in regions])


def release_grid(plan, regions):
    grid = reference_grid(plan, regions)
    grid['packFormatVersion'] = 3
    for pack in grid['packs']:
        pack['coverage'] = [pack['bounds']]
    edges = {tuple(edge['tile']): edge['rectangles'] for edge in plan['edgeTiles']}
    if set(edges) != set(map(tuple, plan['partialSourceTiles'])):
        raise ValueError('Missing coverage for partial tiles')
    by_region = {r['id']: set(map(tuple, plan['regionTiles'][r['id']])) for r in regions}
    for (x, y), coverage in sorted(edges.items()):
        w, s, e, n = tile_box(x, y).bounds
        pack_id = f'pl-x{x:04d}-y{y:04d}-s01'
        grid['packs'].append(dict(id=pack_id, name=f'Drogi {s}–{n}°N, {w}–{e}°E',
                                  bounds=[s, w, n, e], coverage=coverage))
        for region in grid['regions']:
            if (x, y) in by_region[region['id']]:
                region['packIds'].append(pack_id)
    boxes = [p['bounds'] for p in grid['packs']]
    grid['requiredSourceBounds'] = [min(b[0] for b in boxes), min(b[1] for b in boxes),
                                    max(b[2] for b in boxes), max(b[3] for b in boxes)]
    if len(boxes) > 1000:
        raise ValueError('Release exceeds Android catalog pack limit')
    return grid


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('index', type=Path)
    parser.add_argument('output', type=Path)
    parser.add_argument('--rings', type=int, choices=(1, 2), default=2)
    parser.add_argument('--grid', type=Path, default=PLANS / 'poland-grid-v1.json')
    parser.add_argument('--sources', type=Path, default=PLANS / 'geofabrik-sources-2026-11-30.json')
    parser.add_argument('--borders', type=Path, default=BORDERS)
    parser.add_argument('--reference-grid', type=Path, help='Also write a v2 trial grid of fully sourced tiles only')
    parser.add_argument('--release-grid', type=Path, help='Write a v3 grid including certified edge coverage')
    args = parser.parse_args()
    plan = make_plan(args.index, args.grid, args.sources, args.borders, args.rings, include_edges=bool(args.release_grid))
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(plan, separators=(',', ':')) + '\n')
    if args.release_grid:
        grid = release_grid(plan, json.loads(args.grid.read_bytes())['regions'])
        args.release_grid.parent.mkdir(parents=True, exist_ok=True)
        args.release_grid.write_text(json.dumps(grid, ensure_ascii=False, indent=2) + '\n')
    if args.reference_grid:
        grid = reference_grid(plan, json.loads(args.grid.read_bytes())['regions'])
        args.reference_grid.parent.mkdir(parents=True, exist_ok=True)
        args.reference_grid.write_text(json.dumps(grid, ensure_ascii=False, indent=2) + '\n')
        print(f"Reference grid: {len(grid['packs'])} packs")
    print(f"{len(plan['sources'])} sources, {plan['sourceBytes']:,} bytes. "
          f"Tiles fully covered by extracts: {len(plan['fullSourceTiles'])}; "
          f"partially covered: {len(plan['partialSourceTiles'])}. Regions: {len(plan['regionTiles'])}.")
