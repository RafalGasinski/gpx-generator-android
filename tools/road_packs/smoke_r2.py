"""Upload a tiny synthetic release under tests/, leaving production and test files intact."""
import argparse
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path
import re
import shlex
import shutil
import uuid
from zipfile import ZipFile

from publish_r2 import ACTIVE, close_digest, configured_connection, publish, read_object

ROOT = Path(__file__).resolve().parents[2]
ENV_NAMES = {'R2_ENDPOINT_URL', 'R2_BUCKET', 'R2_PUBLIC_BASE_URL', 'AWS_PROFILE',
             'AWS_ACCESS_KEY_ID', 'AWS_SECRET_ACCESS_KEY', 'AWS_SESSION_TOKEN'}


def load_local_env(path):
    """Read literal dotenv values without executing shell commands or displaying credentials."""
    for line in path.read_text().splitlines():
        line = line.strip()
        if not line or line.startswith('#'):
            continue
        if line.startswith('export '):
            line = line[7:].lstrip()
        key, separator, raw = line.partition('=')
        key = key.strip()
        if not separator or key not in ENV_NAMES:
            raise ValueError('Unexpected setting in local R2 environment file')
        try:
            value = shlex.split(raw, comments=True)
        except ValueError:
            raise ValueError(f'Invalid quoting for {key}') from None
        if len(value) != 1 or not value[0]:
            raise ValueError(f'Missing or invalid {key}')
        os.environ[key] = value[0]


class PrefixedClient:
    """Every operation is rooted in tests/; the publisher cannot change production keys."""
    def __init__(self, client, prefix):
        if not prefix.startswith('tests/r2-smoke-') or '..' in prefix or prefix.endswith('/'):
            raise ValueError('Invalid smoke prefix')
        self.client, self.prefix = client, prefix

    def get_object(self, **args):
        return self.client.get_object(**dict(args, Key=self.prefix + '/' + args['Key']))

    def put_object(self, **args):
        return self.client.put_object(**dict(args, Key=self.prefix + '/' + args['Key']))


def prepare_bundle(destination):
    fixture = ROOT/'app/src/test/resources/roadpacks/two-tiles-v2.gpxroads'
    with ZipFile(fixture) as archive:
        manifest = json.loads(archive.read('manifest.json'))
        for tile in manifest['tiles']:
            raw = archive.read(tile['path'])
            if len(raw) != tile['bytes'] or hashlib.sha256(raw).hexdigest() != tile['sha256']:
                raise ValueError('Synthetic fixture checksum mismatch')
    snapshot = manifest['sources'][0]['osmTimestamp']
    release = f'pl-{snapshot[:10]}-r01'
    catalog = dict(schemaVersion=1, release=release, packs=[], regions=[])
    for identifier in ('smoke-west', 'smoke-east'):
        key = f'releases/{release}/{identifier}.gpxroads'
        target = destination/key
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(fixture, target)
        catalog['packs'].append(dict(id=identifier, name=manifest['name'], path=key,
            sizeBytes=fixture.stat().st_size, sha256=hashlib.sha256(fixture.read_bytes()).hexdigest(),
            bounds=manifest['bounds'], formatVersion=2))
        catalog['regions'].append(dict(id=identifier, name=f'TEST synthetic {identifier}', packIds=[identifier]))
    path = destination/ACTIVE
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(catalog, ensure_ascii=False, indent=2)+'\n')
    return catalog


def production_digest(client, bucket):
    current = read_object(client, bucket, ACTIVE)
    return None if current is None else close_digest(current)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--env-file', type=Path, default=ROOT/'.env')
    parser.add_argument('--prefix', help='Resume the same isolated tests/r2-smoke-... upload')
    args = parser.parse_args()
    stage = 'configuration'
    try:
        load_local_env(args.env_file)
        client, bucket, base = configured_connection()
        print('R2 connection: OK (bucket access)', flush=True)
        original = production_digest(client, bucket)
        prefix = args.prefix or 'tests/r2-smoke-' + datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ') + '-' + uuid.uuid4().hex[:8]
        if not re.fullmatch(r'tests/r2-smoke-[A-Za-z0-9-]+', prefix):
            raise ValueError('Invalid smoke prefix')
        local = ROOT/'.artifacts/r2-smoke'/prefix.split('/')[-1]
        catalog = prepare_bundle(local)
        stage = 'upload and checksums'
        isolated = PrefixedClient(client, prefix)
        print(f'Test prefix: {prefix}; payloads: {sum(p["sizeBytes"] for p in catalog["packs"])} bytes', flush=True)
        publish(local, isolated, bucket, f'{base}/{prefix}')
        # A second pass must reuse matching bytes, with no overwrite/delete.
        stage = 'repeat publication'
        publish(local, isolated, bucket, f'{base}/{prefix}')
        stage = 'production catalog check'
        if production_digest(client, bucket) != original:
            raise ValueError('Production catalog changed concurrently; this test only wrote under tests/')
        result = dict(prefix=prefix, catalogUrl=f'{base}/{prefix}/{ACTIVE}',
                      payloadBytes=sum(p['sizeBytes'] for p in catalog['packs']),
                      productionCatalogUnchanged=True, retained=True)
        (local/'result.json').write_text(json.dumps(result, indent=2)+'\n')
        print('Production catalog: unchanged. Test files retained.', flush=True)
        print(f'Local report: {local}/result.json', flush=True)
    except Exception as error:
        # SDK/HTTP exception messages can include account details. Do not dump them or .env.
        code = getattr(error, 'response', {}).get('Error', {}).get('Code')
        code = code or getattr(error, 'code', None)
        print(f'R2 smoke test failed at {stage}: {type(error).__name__}' + (f' ({code})' if code else ''), flush=True)
        if stage == 'configuration' and isinstance(error, ValueError):
            print(str(error), flush=True)  # Our configuration errors contain names/instructions, not values.
        raise SystemExit(1) from None


if __name__ == '__main__':
    main()
