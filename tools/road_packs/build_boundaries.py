#!/usr/bin/env python3
"""Extract complete admin_level=2 country geometry from a local OSM PBF.

Three filtered passes, no node-location index, no network. Missing members and
invalid topology fail instead of repairing or closing a clipped border.
"""
import argparse
import hashlib
import json
import os
import re
from collections import defaultdict
from pathlib import Path

for key in ('OSMIUM_POOL_THREADS', 'OSMIUM_MAX_WORK_QUEUE_SIZE',
            'OSMIUM_MAX_INPUT_QUEUE_SIZE', 'OSMIUM_MAX_OSMDATA_QUEUE_SIZE'):
    os.environ.setdefault(key, '1' if key == 'OSMIUM_POOL_THREADS' else '2')


def assemble_rings(ways):
    """Join reference-complete, unbranched ways by node ID, not coordinates."""
    remaining = dict(ways)
    endpoints = defaultdict(set)
    for key, nodes in ways.items():
        if len(nodes) < 2 or any(a == b for a, b in zip(nodes, nodes[1:])):
            raise ValueError('Degenerate boundary way: %s' % key)
        if nodes[0] != nodes[-1]:
            endpoints[nodes[0]].add(key)
            endpoints[nodes[-1]].add(key)
    if any(len(ids) != 2 for ids in endpoints.values()):
        raise ValueError('Open or branched boundary: endpoint degree must equal 2')
    rings = []
    while remaining:
        key = min(remaining)
        nodes = list(remaining.pop(key))
        while nodes[-1] != nodes[0]:
            candidates = endpoints[nodes[-1]].intersection(remaining)
            if len(candidates) != 1:
                raise ValueError('Boundary cannot be closed unambiguously')
            part = remaining.pop(next(iter(candidates)))
            if part[0] != nodes[-1]:
                part = list(reversed(part))
            nodes.extend(part[1:])
        if len(nodes) < 4:
            raise ValueError('Boundary ring has fewer than four positions')
        rings.append(nodes)
    return rings


def validate_polygons(outers, inners):
    from shapely.geometry import Polygon, MultiPolygon
    from shapely.validation import explain_validity
    for ring in outers + inners:
        if any(abs(a[0] - b[0]) > 180 for a, b in zip(ring, ring[1:])):
            raise ValueError('Dateline wrapping requires splitting before Android export')
    shells = [Polygon(ring) for ring in outers]
    for shape in shells + [Polygon(ring) for ring in inners]:
        if shape.is_empty or not shape.is_valid or shape.area == 0:
            raise ValueError('Invalid boundary ring: ' + explain_validity(shape))
    holes = [[] for _ in shells]
    for ring in inners:
        shape = Polygon(ring)
        candidates = [i for i, shell in enumerate(shells) if shell.contains(shape)]
        if not candidates:
            raise ValueError('Inner ring is not contained in an outer ring')
        index = min(candidates, key=lambda i: shells[i].area)
        holes[index].append(ring)
    polygons = [[ring] + holes[i] for i, ring in enumerate(outers)]
    shape = MultiPolygon([Polygon(part[0], part[1:]) for part in polygons])
    if shape.is_empty or not shape.is_valid:
        raise ValueError('Invalid country topology: ' + explain_validity(shape))
    return polygons, shape.bounds


def extract(path, code, provider="Geofabrik"):
    import osmium
    found = []

    class Relations(osmium.SimpleHandler):
        def relation(self, relation):
            if (relation.tags.get('boundary') == 'administrative'
                    and relation.tags.get('admin_level') == '2'
                    and relation.tags.get('ISO3166-1:alpha2') == code):
                found.append((relation.id, relation.version, dict(relation.tags),
                              [(m.type, m.ref, m.role) for m in relation.members]))

    with osmium.io.Reader(str(path), osmium.osm.osm_entity_bits.RELATION) as reader:
        timestamp = reader.header().get('osmosis_replication_timestamp')
        osmium.apply(reader, Relations())
    if len(found) != 1 or not timestamp:
        raise ValueError('Expected exactly one country relation and a source snapshot timestamp')
    relation_id, version, tags, members = found[0]
    roles = {}
    for kind, ref, role in members:
        if role in ('outer', 'inner'):
            if kind != 'w' or ref in roles:
                raise ValueError('Nested or repeated geometry member: %s' % ref)
            roles[ref] = role
        elif role not in ('subarea', 'admin_centre', 'label', 'highest_point', 'lowest_point'):
            raise ValueError('Unsupported boundary member role: ' + role)
    if not roles:
        raise ValueError('Country relation has no geometry ways')
    print('Relation %s: %s ways; scanning member references' % (relation_id, len(roles)), flush=True)
    ways = {}
    maritime = []

    class Ways(osmium.SimpleHandler):
        def way(self, way):
            ways[way.id] = [ref.ref for ref in way.nodes]
            if way.tags.get('maritime') == 'yes':
                maritime.append(way.id)

    with osmium.io.Reader(str(path), osmium.osm.osm_entity_bits.WAY) as reader:
        osmium.apply(reader, osmium.filter.IdFilter(roles), Ways())
    if set(ways) != set(roles):
        raise ValueError('Missing boundary ways: %s' % sorted(set(roles) - set(ways))[:20])
    needed = {node for nodes in ways.values() for node in nodes}
    coordinates = {}
    print('Reading %s boundary nodes only' % len(needed), flush=True)

    class Nodes(osmium.SimpleHandler):
        def node(self, node):
            coordinates[node.id] = [node.location.lon, node.location.lat]

    with osmium.io.Reader(str(path), osmium.osm.osm_entity_bits.NODE) as reader:
        osmium.apply(reader, osmium.filter.IdFilter(needed), Nodes())
    if set(coordinates) != needed:
        raise ValueError('Missing boundary nodes: %s' % sorted(needed - set(coordinates))[:20])
    rings = {}
    for role in ('outer', 'inner'):
        rings[role] = [[coordinates[node] for node in ring]
                       for ring in assemble_rings({key: nodes for key, nodes in ways.items() if roles[key] == role})]
    polygons, bounds = validate_polygons(rings['outer'], rings['inner'])
    vertex_count = sum(len(ring) for part in polygons for ring in part)
    if vertex_count > 500000 or sum(len(part) for part in polygons) > 10000:
        raise ValueError('Geometry exceeds Android reader limits')
    return {
        'schema': 1,
        'source': 'OpenStreetMap contributors; https://www.openstreetmap.org/relation/%s; via %s' % (relation_id, provider),
        'snapshot': timestamp,
        'license': 'ODbL-1.0; https://www.openstreetmap.org/copyright',
        'countries': [{'code': code, 'name': tags.get('name', code), 'polygons': polygons}]
    }, {
        'country': code, 'relationId': relation_id, 'relationVersion': version,
        'snapshot': timestamp, 'ways': len(ways), 'uniqueNodes': len(coordinates),
        'positions': vertex_count, 'outerRings': len(rings['outer']),
        'innerRings': len(rings['inner']), 'boundsWestSouthEastNorth': bounds,
        'maritimeWays': len(maritime), 'topology': 'valid; no repairs or simplification',
        'sourceFile': path.name,
        'warning': 'Includes the OSM administrative maritime extent. Geometry is not legal crossing permission.'
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source', type=Path)
    parser.add_argument('output', type=Path)
    parser.add_argument('--country', default='PL')
    parser.add_argument('--provider', default='Geofabrik', help='Provenance of the local source PBF')
    args = parser.parse_args()
    if not re.fullmatch('[A-Z]{2}', args.country):
        parser.error('Expected an uppercase alpha-2 country code')
    dataset, report = extract(args.source, args.country, args.provider)
    digest = hashlib.sha256()
    with args.source.open('rb') as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b''):
            digest.update(chunk)
    report['sourceSha256'] = digest.hexdigest()
    payload = (json.dumps(dataset, ensure_ascii=False, separators=(',', ':'), allow_nan=False) + '\n').encode('utf-8')
    if len(payload) > 32 * 1024 * 1024:
        raise ValueError('Dataset exceeds Android input size limit')
    report['sizeBytes'] = len(payload)
    report['sha256'] = hashlib.sha256(payload).hexdigest()
    args.output.parent.mkdir(parents=True, exist_ok=True)
    temporary = args.output.with_suffix(args.output.suffix + '.part')
    temporary.write_bytes(payload)
    temporary.replace(args.output)
    report_path = args.output.with_suffix('.report.json')
    report_path.write_text(json.dumps(report, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    print(json.dumps(report, ensure_ascii=False, indent=2), flush=True)


if __name__ == '__main__':
    main()
