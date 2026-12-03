#!/usr/bin/env python3
"""Split the complete Beskidy v2 pack into three adjacent test regions, offline.

Each output is clipped to bounds within the source's declared complete coverage.
Ways retain their full geometry/IDs, including beyond a region boundary.
"""
import argparse
import hashlib
import io
import json
from pathlib import Path
import struct
import tempfile
import zipfile

from build_pack import PackBuilder, HIGHWAYS


def read_tile(raw):
    inp = io.BytesIO(raw)
    if inp.read(8) != b'GPXRD002':
        raise ValueError('Expected v2 source tile')
    count, way_count = struct.unpack('>II', inp.read(8))
    nodes = {}
    for _ in range(count):
        node, lat, lon = struct.unpack('>qii', inp.read(16))
        nodes[node] = (node, lat, lon)
    for _ in range(way_count):
        way, highway, direction, access, roundabout, length = struct.unpack('>qBBBBH', inp.read(14))
        surface = None if length == 65535 else inp.read(length).decode('utf-8')
        refs = struct.unpack('>I', inp.read(4))[0]
        points = [nodes[struct.unpack('>q', inp.read(8))[0]] for _ in range(refs)]
        tags = dict(highway=HIGHWAYS[highway], oneway=('no', 'yes', '-1')[direction], motorcycle=('yes', 'no')[access])
        if surface is not None:
            tags['surface'] = surface
        if roundabout:
            tags['junction'] = 'roundabout'
        yield way, tags, points
    if inp.read():
        raise ValueError('Trailing bytes')


def build_release(source, output, release='test-001', plans=None):
    output = Path(output)
    plans = plans or [('beskidy-zachod', 'Beskidy — zachód (Żywiec)', (49.64,19.09,50.05,19.45)),
             ('beskidy-centrum', 'Beskidy — centrum (Wadowice)', (49.64,19.45,50.05,19.80)),
             ('beskidy-wschod', 'Beskidy — wschód (Skawina, południe Krakowa)', (49.64,19.80,50.05,20.15))]
    catalog = dict(schemaVersion=1, release=release, packs=[], regions=[])
    with zipfile.ZipFile(source) as archive, tempfile.TemporaryDirectory() as work:
        meta = json.loads(archive.read('manifest.json'))
        if meta['version'] != 2:
            raise ValueError('Source pack must be v2')
        for region_id, name, bounds in plans:
            s,w,n,e = bounds
            parent = meta['bounds']
            if not (parent['minLat'] <= s < n <= parent['maxLat'] and parent['minLon'] <= w < e <= parent['maxLon']):
                raise ValueError('Cannot claim coverage beyond source pack')
            builder = PackBuilder(Path(work) / (region_id + '.sqlite'), bounds)
            try:
                for tile in meta['tiles']:
                    raw = archive.read(tile['path'])
                    if len(raw) != tile['bytes'] or hashlib.sha256(raw).hexdigest() != tile['sha256']:
                        raise ValueError('Invalid source checksum')
                    for way, tags, points in read_tile(raw):
                        builder.add_way(way,tags,points)
                path = 'releases/%s/%s.gpxroads' % (release,region_id)
                target = output / path
                manifest = builder.write(target,name,meta['sources'])
                catalog['packs'].append(dict(id=region_id,name=name,path=path,sizeBytes=target.stat().st_size,
                    sha256=hashlib.sha256(target.read_bytes()).hexdigest(),bounds=manifest['bounds'],formatVersion=2))
                catalog['regions'].append(dict(id=region_id,name=name,packIds=[region_id]))
                print('%s: %s bytes, %s ways' % (region_id,target.stat().st_size,builder.count),flush=True)
            finally:
                builder.close()
    destination = output / 'catalog/regions.json'
    destination.parent.mkdir(parents=True,exist_ok=True)
    temporary = destination.with_suffix('.json.part')
    temporary.write_text(json.dumps(catalog,ensure_ascii=False,indent=2)+'\n')
    temporary.replace(destination)
    return catalog


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source',type=Path)
    parser.add_argument('output',type=Path)
    args = parser.parse_args()
    build_release(args.source,args.output)
