#!/usr/bin/env python3
"""Verify dated source sizes, MD5 and common PBF-header timestamp before large downloads."""
import argparse
import concurrent.futures
import json
import os
import re
from pathlib import Path
import struct
import urllib.request


def first_header(raw):
    if len(raw)<4:
        raise ValueError('Missing PBF header')
    length=struct.unpack('>I',raw[:4])[0]
    if not 0<length<65536:
        raise ValueError('Invalid PBF header length')
    header=raw[4:4+length]
    def varint(pos):
        value=shift=0
        while True:
            byte=header[pos];pos+=1;value|=(byte&127)<<shift
            if byte<128:return value,pos
            shift+=7
            if shift>63:raise ValueError('Invalid varint')
    pos=0;size=None
    while pos<len(header):
        tag,pos=varint(pos)
        if tag&7==0:
            value,pos=varint(pos)
            if tag>>3==3:size=value
        elif tag&7==2:
            count,pos=varint(pos);pos+=count
        else:raise ValueError('Unexpected PBF wire type')
    if not size or 4+length+size>len(raw):
        raise ValueError('Incomplete PBF header blob')
    return raw[:4+length+size]


def inspect(item):
    url=item['url']
    if not url.startswith('https://download.geofabrik.de/'):
        raise ValueError('Unexpected host')
    with urllib.request.urlopen(urllib.request.Request(url,method='HEAD'),timeout=30) as reply:
        size=int(reply.headers['Content-Length'])
    with urllib.request.urlopen(url+'.md5',timeout=30) as reply:
        fields=reply.read(4096).decode().split()
        if not fields or not re.fullmatch(r'[0-9a-fA-F]{32}', fields[0]):
            raise ValueError('Invalid source MD5: '+item['id'])
        md5=fields[0].lower()
    with urllib.request.urlopen(urllib.request.Request(url,headers={'Range':'bytes=0-65535'}),timeout=45) as reply:
        raw=reply.read(65536)
    import osmium
    with osmium.io.Reader(osmium.io.FileBuffer(first_header(raw),'pbf')) as reader:
        timestamp=reader.header().get('osmosis_replication_timestamp')
    if size<=0 or not timestamp:
        raise ValueError('Invalid source metadata')
    print(item['id'],size,timestamp,flush=True)
    return dict(item,bytes=size,md5=md5,snapshotTimestamp=timestamp,status=200)


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('plan',type=Path)
    args=parser.parse_args()
    os.environ['OSMIUM_POOL_THREADS']='1'
    data=json.loads(args.plan.read_text())
    with concurrent.futures.ThreadPoolExecutor(max_workers=3) as pool:
        verified=list(pool.map(inspect,data['sources']))
    if len({s['snapshotTimestamp'] for s in verified})!=1:
        raise ValueError('Sources do not share one OSM snapshot')
    data['sources']=verified
    temporary=args.plan.with_suffix('.json.part')
    temporary.write_text(json.dumps(data,indent=2));temporary.replace(args.plan)
    print('Verified sources:',len(verified),'GB:',sum(s['bytes'] for s in verified)/1e9,flush=True)
