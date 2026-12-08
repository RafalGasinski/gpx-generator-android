#!/usr/bin/env python3
"""Resumable, low-resource build from a reviewed list of dated Geofabrik extracts.

This orchestrator does not decide geographic coverage: the reviewed sources-plan
must supply every country/region intersecting its rectangle. One source at a time,
file-backed node index, bounded SQLite cache, disk reserve checked while building.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import time

from build_pack import PackBuilder,HIGHWAYS,file_sha256
from build_grid_release import catalog_from_parent


STATUS_PATH=None
STATUS={}

def progress(**values):
    STATUS.update(values)
    STATUS['updatedAt']=time.strftime('%Y-%m-%dT%H:%M:%SZ',time.gmtime())
    if STATUS_PATH is not None:
        temporary=STATUS_PATH.with_suffix('.json.part')
        temporary.write_text(json.dumps(STATUS,ensure_ascii=False,indent=2))
        temporary.replace(STATUS_PATH)


def reserve(path,minimum=12*1024**3):
    if shutil.disk_usage(path).free<minimum:
        raise RuntimeError('Less than 12 GiB free disk space; stopping before filling the system disk')


def digest(path,algorithm):
    value=hashlib.new(algorithm)
    with Path(path).open('rb') as stream:
        for chunk in iter(lambda:stream.read(1024*1024),b''):
            value.update(chunk)
    return value.hexdigest()


def fetch(item,directory):
    directory.mkdir(parents=True,exist_ok=True)
    url=item['url']
    if not url.startswith('https://download.geofabrik.de/') or not item['id'].replace('-','').isalnum():
        raise ValueError('Only reviewed Geofabrik source URLs/IDs allowed')
    target=directory/(item['id']+'.osm.pbf')
    expected=item.get('md5','')
    if len(expected)!=32:
        raise ValueError('Invalid source checksum')
    if target.is_file() and target.stat().st_size==item['bytes'] and digest(target,'md5')==expected:
        print('Cached source:',item['id'],flush=True)
        return target
    partial=target.with_suffix('.pbf.part')
    if partial.is_file() and partial.stat().st_size>=item['bytes']:
        if partial.stat().st_size==item['bytes'] and digest(partial,'md5')==expected:
            partial.replace(target);return target
        partial.unlink()
    reserve(directory)
    progress(stage='download',source=item['id'],sourceBytes=item['bytes'],downloadedBytes=partial.stat().st_size if partial.exists() else 0)
    print('Downloading:',item['id'],item['bytes'],'bytes',flush=True)
    command=['curl','-fLsS','--retry','2','--retry-delay','3','--connect-timeout','20',
        '--continue-at','-','--output',str(partial),url]
    proc=subprocess.Popen(command)
    try:
        while proc.poll() is None:
            reserve(directory)
            progress(downloadedBytes=partial.stat().st_size if partial.exists() else 0)
            time.sleep(2)
        if proc.returncode:
            raise RuntimeError('Download failed: '+item['id'])
    except BaseException:
        proc.terminate();proc.wait()
        raise
    if partial.stat().st_size!=item['bytes'] or digest(partial,'md5')!=expected:
        raise ValueError('Incomplete/corrupt source: '+item['id'])
    partial.replace(target)
    return target


def stage_sources(reviewed, work, local_sources=None, *, download_missing=False):
    # Configure libosmium BEFORE importing it or creating its default thread pool.
    for key in ('OSMIUM_POOL_THREADS','OSMIUM_MAX_WORK_QUEUE_SIZE','OSMIUM_MAX_INPUT_QUEUE_SIZE','OSMIUM_MAX_OSMDATA_QUEUE_SIZE'):
        os.environ[key]='1' if key=='OSMIUM_POOL_THREADS' else '2'
    import osmium
    files=[];timestamp=None;source_meta=[]
    # Verify source headers and hashes BEFORE accepting a mixed set of snapshots.
    for source_index,item in enumerate(reviewed['sources']):
        progress(sourceIndex=source_index+1,sourceCount=len(reviewed['sources']))
        if local_sources is None or download_missing:
            path=fetch(item, work/'sources' if local_sources is None else local_sources)
        else:
            if not item['id'].replace('-', '').isalnum():
                raise ValueError('Invalid local source ID')
            path=local_sources/(item['id']+'.osm.pbf')
            if not path.is_file() or path.stat().st_size != item['bytes'] or digest(path,'md5') != item['md5']:
                raise ValueError('Missing or inconsistent local source: '+item['id'])
        with osmium.io.Reader(str(path)) as reader:
            current=reader.header().get('osmosis_replication_timestamp')
        if not current or current != item.get('snapshotTimestamp',current) or (timestamp is not None and current!=timestamp):
            raise ValueError('Source snapshots differ: '+item['id']+' '+str(current)+' vs '+str(timestamp))
        timestamp=current
        source_meta.append(dict(url=item['url'],osmTimestamp=current,sha256=file_sha256(path)))
        files.append((item,path))
        print('Source verified:',item['id'],current,flush=True)
    # Keep a reusable staging database; reruns deduplicate already completed ways.
    database=work/'roads.sqlite'
    if database.exists():
        # PackBuilder initializes schema; resume requires explicitly opening existing schema.
        builder=PackBuilder.__new__(PackBuilder)
        import sqlite3
        builder.db=sqlite3.connect(str(database));builder.bounds=reviewed['bounds']
        builder.db.execute('PRAGMA journal_mode=WAL');builder.db.execute('PRAGMA cache_size=-16384')
        builder.count=builder.db.execute('SELECT count(*) FROM ways').fetchone()[0]
    else:
        builder=PackBuilder(database,reviewed['bounds'])
    builder.db.execute('PRAGMA journal_mode=WAL')
    builder.db.execute('PRAGMA synchronous=NORMAL')
    completed_file=work/'completed-sources.json'
    completed=json.loads(completed_file.read_text()) if completed_file.exists() else {}
    try:
        for (item,path),meta in zip(files,source_meta):
            if completed.get(item['id'])==meta['sha256']:
                print('Already staged:',item['id'],flush=True);continue
            reserve(work)
            node_index=work/'nodes.idx'
            # A previous interrupted index is disposable; source PBF remains reusable.
            node_index.unlink(missing_ok=True)
            progress(stage='processing',source=item['id'],indexedNodes=0,stagedWays=builder.count)
            print('Processing source:',item['id'],flush=True)
            # The temporary node index grows before the first way arrives.
            class IndexProgress(osmium.SimpleHandler):
                indexed = 0

                def node(self, node):
                    self.indexed += 1
                    if self.indexed % 65536 == 0:
                        reserve(work)
                        progress(indexedNodes=self.indexed)

            monitor = IndexProgress()

            ways = osmium.FileProcessor(str(path), entities=osmium.osm.NODE | osmium.osm.WAY)
            ways.with_locations('sparse_file_array,' + str(node_index))
            ways.with_filter(monitor)
            ways.with_filter(osmium.filter.EntityFilter(osmium.osm.WAY))
            ways.with_filter(osmium.filter.TagFilter(*[('highway', value) for value in HIGHWAYS]))
            for checked, way in enumerate(ways):
                if checked % 10000 == 0:
                    reserve(work)
                    progress(stagedWays=builder.count)
                if any(not ref.location.valid() for ref in way.nodes):
                    raise ValueError('Missing source nodes: '+str(way.id))
                builder.add_way(way.id,dict(way.tags),[(r.ref,r.location.y,r.location.x) for r in way.nodes])
            del ways
            node_index.unlink(missing_ok=True)
            builder.db.commit()
            completed[item['id']]=meta['sha256']
            temporary=completed_file.with_suffix('.json.part')
            temporary.write_text(json.dumps(completed,indent=2));temporary.replace(completed_file)
            print('Staged source:',item['id'],'unique ways:',builder.count,flush=True)
        return builder, source_meta
    except BaseException:
        builder.close()
        raise


def build(sources_plan,grid_plan,work,output,release):
    work=Path(work);work.mkdir(parents=True,exist_ok=True)
    parent=work/'parent.gpxroads'
    reviewed=json.loads(Path(sources_plan).read_text())
    plan=json.loads(Path(grid_plan).read_text())
    if reviewed['bounds']!=plan['requiredSourceBounds'] or any('error' in s or s.get('bytes',0)<=0 for s in reviewed['sources']):
        raise ValueError('Incomplete preflight or different coverage')
    fingerprint=hashlib.sha256(json.dumps(reviewed,sort_keys=True).encode()).hexdigest()
    stamp=work/'build-input.sha256'
    if stamp.exists() and stamp.read_text()!=fingerprint:
        raise ValueError('Work directory belongs to another source snapshot; use a new directory')
    stamp.write_text(fingerprint)
    if not parent.exists():
        builder,source_meta=stage_sources(reviewed,work)
        try:
            reserve(work)
            progress(stage='parent-pack',stagedWays=builder.count)
            print('Writing complete parent pack',flush=True)
            builder.write(parent,'Polska — pełne źródło prostokątne',source_meta)
        finally:
            builder.close()
    print('Building grid release',release,flush=True)
    progress(stage='grid',producedPacks=0,packCount=len(plan['packs']))
    existing=Path(output)/'catalog/regions.json'
    if (Path(output)/'releases'/release).exists():
        catalog=json.loads(existing.read_text())
        if catalog['release']!=release:
            raise ValueError('Existing release does not match the catalog')
        for item in catalog['packs']:
            file=Path(output)/item['path']
            if file.stat().st_size!=item['sizeBytes'] or digest(file,'sha256')!=item['sha256']:
                raise ValueError('Existing immutable release is incomplete/corrupt')
        print('Reusing verified release:',release,flush=True)
    else:
        catalog=catalog_from_parent(parent,plan,output,release,on_pack=lambda count: progress(producedPacks=count))
    progress(stage='files-ready',producedPacks=len(catalog['packs']),totalBytes=sum(p['sizeBytes'] for p in catalog['packs']))
    lines=['# Zmierzone rozmiary paczek Polski','', '| Region | Pliki | MB |','| --- | ---: | ---: |']
    sizes={p['id']:p['sizeBytes'] for p in catalog['packs']}
    for region in catalog['regions']:
        lines.append('| %s | %s | %.1f |' % (region['name'],len(region['packIds']),sum(sizes[p] for p in region['packIds'])/1e6))
    lines+=['','Unikalne pliki razem: %.1f MB.' % (sum(sizes.values())/1e6)]
    (Path(output).parent/'rozmiary-paczek-polska.md').write_text('\n'.join(lines)+'\n')
    print('DONE packs:',len(catalog['packs']),'bytes:',sum(p['sizeBytes'] for p in catalog['packs']),flush=True)


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('sources_plan',type=Path);parser.add_argument('grid_plan',type=Path)
    parser.add_argument('work',type=Path);parser.add_argument('output',type=Path)
    parser.add_argument('--release',required=True)
    parser.add_argument('--progress',type=Path)
    parser.add_argument('--android-check',action='store_true')
    parser.add_argument('--log',type=Path)
    args=parser.parse_args()
    if args.log is not None:
        args.log.parent.mkdir(parents=True,exist_ok=True)
        log=args.log.open('a',buffering=1)
        os.dup2(log.fileno(),sys.stdout.fileno());os.dup2(log.fileno(),sys.stderr.fileno())
    STATUS_PATH=args.progress
    if STATUS_PATH is not None:STATUS_PATH.parent.mkdir(parents=True,exist_ok=True)
    try:
        build(args.sources_plan,args.grid_plan,args.work,args.output,args.release)
        if args.android_check:
            progress(stage='android-verification')
            subprocess.run(['./gradlew',':app:checkProductionRoadRouting',
                f'-ProadPackCheckRoot={args.output.resolve()}','--offline','--max-workers=1'],check=True)
            progress(stage='complete',androidVerification='passed')
        else:progress(stage='complete')
    except BaseException as error:
        progress(stage='failed',error=str(error) or type(error).__name__)
        raise
