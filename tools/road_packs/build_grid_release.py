#!/usr/bin/env python3
"""Build a real catalog from a grid plan and a COMPLETE v2 parent road pack.

No network calls. Parent pack is produced once from reference-complete, consistent
OSM sources. Merely declaring a bbox while supplying only Poland is not sufficient
for border cells. The producer remains responsible for complete source coverage.
"""
import argparse
from datetime import datetime, timezone
import hashlib
import json
from pathlib import Path
import re
import tempfile
import zipfile

from build_pack import grid_digest, tile_keys


def box(values):
    s,w,n,e = values
    return dict(minLat=s,minLon=w,maxLat=n,maxLon=e)


def catalog_from_parent(source,plan,output,release,on_pack=None):
    if not re.fullmatch(r'[a-z0-9][a-z0-9-]{0,79}',release):
        raise ValueError('Invalid immutable release ID')
    if plan['planVersion'] != 1 or plan['packFormatVersion'] not in (2, 3):
        raise ValueError('Unsupported plan')
    output=Path(output)
    release_dir=output/'releases'/release
    if release_dir.exists():
        raise ValueError('Release already exists; choose a new ID rather than overwrite published files')
    catalog=dict(schemaVersion=1,release=release,packs=[],regions=[])
    with zipfile.ZipFile(source) as parent:
        meta=json.loads(parent.read('manifest.json'))
        version = plan['packFormatVersion']
        if version == 3:
            if (meta['format'] != 'gpx-generator-tile-store' or meta['version'] != 3
                    or meta.get('gridSha256') != grid_digest(plan)):
                raise ValueError('Tile store belongs to a different coverage grid')
        elif meta['version'] != 2 or meta['format'] != 'gpx-generator-road-pack':
            raise ValueError('Expected v2 parent pack')
        b=meta['bounds']; s,w,n,e=plan['requiredSourceBounds']
        if not (b['minLat']<=s<n<=b['maxLat'] and b['minLon']<=w<e<=b['maxLon']):
            raise ValueError('Parent pack does not cover the planned source rectangle')
        indexed={(t['x'],t['y']):t for t in meta['tiles']}
        known=set()
        for item in plan['packs']:
            if not re.fullmatch(r'[a-z0-9][a-z0-9-]{0,79}',item['id']) or item['id'] in known:
                raise ValueError('Invalid or duplicate pack ID')
            known.add(item['id'])
            ps,pw,pn,pe=item['bounds']
            if not (s<=ps<pn<=n and w<=pw<pe<=e) or not item['name'] or len(item['name'])>200:
                raise ValueError('Invalid pack bounds/name')
            if version == 3:
                areas = item['coverage']
                if not 1 <= len(areas) <= 1024 or any(not (ps <= a < c <= pn and pw <= b < d <= pe)
                                                          for a, b, c, d in areas):
                    raise ValueError('Invalid pack coverage')
            if any(key not in indexed for key in tile_keys(item['bounds'])):
                raise ValueError('Missing source tiles')
        region_ids=set()
        for region in plan['regions']:
            if not re.fullmatch(r'[a-z0-9][a-z0-9-]{0,79}',region['id']) or region['id'] in region_ids:
                raise ValueError('Invalid or duplicate region ID')
            region_ids.add(region['id'])
            if not region['name'] or len(region['name'])>200:
                raise ValueError('Invalid region name')
            refs=region['packIds']
            if not refs or len(refs)!=len(set(refs)) or not set(refs)<=known:
                raise ValueError('Invalid region pack references')
        release_dir.parent.mkdir(parents=True,exist_ok=True)
        # Whole release is staged locally. Catalog is written last and only contains real files/hashes.
        with tempfile.TemporaryDirectory(dir=release_dir.parent,prefix='.build-') as work:
            staged=Path(work)/release
            staged.mkdir()
            for item in plan['packs']:
                tiles=[indexed[key] for key in tile_keys(item['bounds'])]
                target=staged/(item['id']+'.gpxroads')
                manifest=dict(meta, name=item['name'],bounds=box(item['bounds']),tiles=tiles,
                    createdAt=datetime.now(timezone.utc).isoformat())
                if version == 3:
                    manifest.pop('gridSha256')
                    manifest.update(format='gpx-generator-road-pack', coverage=list(map(box, item['coverage'])))
                with zipfile.ZipFile(target,'w',zipfile.ZIP_DEFLATED,compresslevel=6) as out:
                    for tile in tiles:
                        digest=hashlib.sha256(); count=0
                        with parent.open(tile['path']) as inp, out.open(tile['path'],'w') as stream:
                            while True:
                                chunk=inp.read(64*1024)
                                if not chunk:
                                    break
                                stream.write(chunk);digest.update(chunk);count+=len(chunk)
                        if count!=tile['bytes'] or digest.hexdigest()!=tile['sha256']:
                            raise ValueError('Invalid source tile checksum')
                    out.writestr('manifest.json',json.dumps(manifest,ensure_ascii=False,separators=(',',':')))
                digest=hashlib.sha256()
                with target.open('rb') as inp:
                    for chunk in iter(lambda:inp.read(64*1024),b''):
                        digest.update(chunk)
                size=target.stat().st_size
                if size>2*1024**3:
                    raise ValueError('Pack exceeds Android size limit; use a finer plan')
                catalog['packs'].append(dict(id=item['id'],name=item['name'],path='releases/%s/%s.gpxroads'%(release,item['id']),
                    sizeBytes=size,sha256=digest.hexdigest(),bounds=manifest['bounds'],formatVersion=version))
                if version == 3:
                    catalog['packs'][-1]['coverage'] = manifest['coverage']
                if on_pack is not None:on_pack(len(catalog['packs']))
            catalog['regions']=[dict(id=r['id'],name=r['name'],packIds=r['packIds']) for r in plan['regions']]
            staged.replace(release_dir)
    destination=output/'catalog/regions.json'
    destination.parent.mkdir(parents=True,exist_ok=True)
    temporary=destination.with_suffix('.json.part')
    temporary.write_text(json.dumps(catalog,ensure_ascii=False,indent=2)+'\n')
    temporary.replace(destination)
    return catalog


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('parent',type=Path)
    parser.add_argument('plan',type=Path)
    parser.add_argument('output',type=Path)
    parser.add_argument('--release',required=True)
    args=parser.parse_args()
    result=catalog_from_parent(args.parent,json.loads(args.plan.read_text()),args.output,args.release)
    print('Built packs:',len(result['packs']),'regions:',len(result['regions']))
