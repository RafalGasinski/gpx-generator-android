#!/usr/bin/env python3
"""Convert a saved Overpass country relation + ways/out-geom response to local PBF.

No network. The saved query establishes the historical date, or the response's
OSM base timestamp is used. Completeness/topology are checked by build_boundaries.
"""
import argparse
import hashlib
import json
from datetime import datetime
from pathlib import Path
import re


def convert(response, query, target):
    import osmium
    payload = response.read_bytes()
    document = json.loads(payload)
    if document.get('remark'):
        raise ValueError('Overpass returned an error: ' + document['remark'])
    base = document['osm3s']['timestamp_osm_base']
    requested = re.findall(r'\[date:\s*"([^"]+)"\]', query.read_text())
    if len(requested) > 1:
        raise ValueError('Ambiguous historical date')
    snapshot = requested[0] if requested else base
    if datetime.fromisoformat(snapshot.replace('Z', '+00:00')) > datetime.fromisoformat(base.replace('Z', '+00:00')):
        raise ValueError('Requested snapshot is newer than server data')
    relations = [e for e in document['elements'] if e['type'] == 'relation']
    if len(relations) != 1:
        raise ValueError('Expected exactly one country relation')
    nodes = {}
    ways = []
    for element in document['elements']:
        if element['type'] != 'way':
            continue
        refs = element['nodes']
        geometry = element['geometry']
        if len(refs) != len(geometry):
            raise ValueError('Incomplete way geometry')
        for ref, point in zip(refs, geometry):
            coordinate = (point['lon'], point['lat'])
            if ref in nodes and nodes[ref] != coordinate:
                raise ValueError('Conflicting node coordinates')
            nodes[ref] = coordinate
        ways.append(element)
    if not ways:
        raise ValueError('No boundary ways')
    header = osmium.io.Header()
    header.set('osmosis_replication_timestamp', snapshot)
    temporary = target.with_suffix('.part.osm.pbf')
    target.parent.mkdir(parents=True, exist_ok=True)
    if temporary.exists():
        raise ValueError('Temporary output already exists: ' + str(temporary))
    with osmium.SimpleWriter(str(temporary), header=header) as writer:
        for ref, coordinate in sorted(nodes.items()):
            writer.add_node(osmium.osm.mutable.Node(id=ref, location=coordinate))
        for way in sorted(ways, key=lambda e: e['id']):
            writer.add_way(osmium.osm.mutable.Way(id=way['id'], nodes=way['nodes'], tags=way.get('tags', {})))
        relation = relations[0]
        writer.add_relation(osmium.osm.mutable.Relation(id=relation['id'], version=relation.get('version', 0),
            tags=relation['tags'], members=[(m['type'][0], m['ref'], m['role']) for m in relation['members']]))
    temporary.replace(target)
    report = dict(snapshot=snapshot, osmBase=base, historical=bool(requested),
                  responseSha256=hashlib.sha256(payload).hexdigest(),
                  querySha256=hashlib.sha256(query.read_bytes()).hexdigest(),
                  note='Derived geometry-only PBF; non-geometry member objects and original way/node metadata omitted.')
    target.with_suffix('.provenance.json').write_text(json.dumps(report, indent=2) + '\n')
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('response', type=Path)
    parser.add_argument('query', type=Path)
    parser.add_argument('output', type=Path)
    args = parser.parse_args()
    print(json.dumps(convert(args.response, args.query, args.output), indent=2))


if __name__ == '__main__':
    main()
