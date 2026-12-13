"""Publish a verified bundle using create-only payloads and a catalog committed last."""
import hashlib
import io
import json
import os
from pathlib import Path
import re
from urllib.parse import urlsplit
from urllib.request import Request, urlopen

IMMUTABLE = 'public, max-age=31536000, immutable'
ACTIVE = 'catalog/regions.json'
CANONICAL = re.compile(r'pl-\d{4}-\d{2}-\d{2}-r\d{2}')


def digest(stream):
    result, size = hashlib.sha256(), 0
    while True:
        part = stream.read(128 * 1024)
        if not part:
            break
        result.update(part)
        size += len(part)
    return result.hexdigest(), size


def read_object(client, bucket, key):
    try:
        return client.get_object(Bucket=bucket, Key=key)
    except Exception as error:
        if getattr(error, 'response', {}).get('Error', {}).get('Code') in ('NoSuchKey', '404'):
            return None
        raise


def close_digest(obj):
    body = obj['Body']
    try:
        return digest(body)
    finally:
        body.close()


def public_digest(base, key):
    request = Request(f'{base}/{key}', headers={'Cache-Control': 'no-cache',
                                               'User-Agent': 'GPX-Generator-RoadPackPublisher/1.0'})
    with urlopen(request, timeout=90) as response:
        return digest(response)


def local_bundle(bundle):
    bundle = Path(bundle).resolve()
    raw = (bundle / ACTIVE).read_bytes()
    if len(raw) > 1024 * 1024:
        raise ValueError('Catalog exceeds 1 MiB')
    catalog = json.loads(raw)
    release = catalog['release']
    if not CANONICAL.fullmatch(release):
        raise ValueError('Publish requires a canonical pl-YYYY-MM-DD-rNN release')
    seen = set()
    for pack in catalog['packs']:
        identifier = pack['id']
        if not re.fullmatch(r'[a-z0-9][a-z0-9-]{0,79}', identifier):
            raise ValueError('Invalid pack ID')
        key = f'releases/{release}/{identifier}.gpxroads'
        if key != pack['path'] or key in seen:
            raise ValueError('Unexpected or duplicate pack path')
        seen.add(key)
        path = (bundle / key).resolve()
        if bundle not in path.parents or path.is_symlink():
            raise ValueError('Pack outside bundle')
        with path.open('rb') as stream:
            if digest(stream) != (pack['sha256'], pack['sizeBytes']):
                raise ValueError(f'Local checksum mismatch: {key}')
    if not seen:
        raise ValueError('Empty release')
    return raw, catalog


def create_verified(client, bucket, key, stream, expected, content_type, cache_control):
    existing = read_object(client, bucket, key)
    if existing is None:
        try:
            client.put_object(Bucket=bucket, Key=key, Body=stream, ContentLength=expected[1],
                              ContentType=content_type, CacheControl=cache_control,
                              Metadata={'sha256': expected[0]}, IfNoneMatch='*')
        except Exception as error:
            # A competing or ambiguously completed create must still match our bytes.
            if getattr(error, 'response', {}).get('Error', {}).get('Code') != 'PreconditionFailed':
                raise
        existing = read_object(client, bucket, key)
    if existing is None or close_digest(existing) != expected:
        raise ValueError(f'Remote checksum mismatch; refusing to overwrite: {key}')


def publish(bundle, client, bucket, public_base, public_reader=public_digest):
    raw, catalog = local_bundle(bundle)
    bundle = Path(bundle)
    current = read_object(client, bucket, ACTIVE)
    previous, etag = None, None
    if current is not None:
        try:
            previous = current['Body'].read(1024 * 1024 + 1)
        finally:
            current['Body'].close()
        if len(previous) > 1024 * 1024:
            raise ValueError('Remote catalog exceeds 1 MiB')
        etag = current['ETag']
        old_release = json.loads(previous)['release']
        if old_release == catalog['release'] and previous != raw:
            raise ValueError('Published release catalog differs; choose another revision')
        if CANONICAL.fullmatch(old_release) and old_release > catalog['release']:
            raise ValueError('Refusing to replace a newer release; rollback is a separate operation')
        backup = bundle / '.publication-backups'
        backup.mkdir(exist_ok=True)
        (backup / f'{hashlib.sha256(previous).hexdigest()}.json').write_bytes(previous)

    for index, pack in enumerate(catalog['packs'], 1):
        key = pack['path']
        expected = pack['sha256'], pack['sizeBytes']
        print(f'R2: {index}/{len(catalog["packs"])} · {key}', flush=True)
        with (bundle / key).open('rb') as stream:
            create_verified(client, bucket, key, stream, expected, 'application/octet-stream', IMMUTABLE)
        if public_reader(public_base, key) != expected:
            raise ValueError(f'Public URL checksum mismatch: {key}')

    checksum = hashlib.sha256(raw).hexdigest(), len(raw)
    create_verified(client, bucket, f'releases/{catalog["release"]}/regions.json', io.BytesIO(raw),
                    checksum, 'application/json', IMMUTABLE)
    if previous != raw:
        condition = {'IfMatch': etag} if etag else {'IfNoneMatch': '*'}
        client.put_object(Bucket=bucket, Key=ACTIVE, Body=raw, ContentType='application/json',
                          CacheControl='no-cache', Metadata={'sha256': checksum[0]}, **condition)
    # Do not roll back automatically after an ambiguous error or a concurrent publication.
    if public_reader(public_base, ACTIVE) != checksum:
        raise ValueError('Public catalog differs after publication. Check cache or a concurrent publisher; no rollback attempted.')
    print(f'Published {catalog["release"]}: {public_base}/{ACTIVE}', flush=True)


def configured_connection():
    endpoint = os.environ.get('R2_ENDPOINT_URL', '').rstrip('/')
    bucket = os.environ.get('R2_BUCKET', '')
    base = os.environ.get('R2_PUBLIC_BASE_URL', '').rstrip('/')
    parsed = urlsplit(base)
    if not re.fullmatch(r'https://[a-f0-9]{32}(?:\.(?:eu|fedramp))?\.r2\.cloudflarestorage\.com', endpoint):
        raise ValueError('Set R2_ENDPOINT_URL to your HTTPS Cloudflare S3 endpoint')
    if not re.fullmatch(r'[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]', bucket):
        raise ValueError('Set R2_BUCKET to the road-pack bucket name')
    if parsed.scheme != 'https' or not parsed.hostname or parsed.username or parsed.password or parsed.query or parsed.fragment:
        raise ValueError('Set R2_PUBLIC_BASE_URL to the public HTTPS bucket URL')
    try:
        import boto3
        from botocore.config import Config
        from botocore.exceptions import BotoCoreError, ClientError
    except ImportError as error:
        raise ValueError('Install tools/road_packs/requirements-publish.txt') from error
    if tuple(int(part) for part in boto3.__version__.split('.')[:2]) < (1, 40):
        raise ValueError('Upgrade boto3 using tools/road_packs/requirements-publish.txt')
    try:
        session = boto3.Session()
        if session.get_credentials() is None:
            raise ValueError('Configure an AWS profile or AWS_ACCESS_KEY_ID and AWS_SECRET_ACCESS_KEY locally')
        client = session.client('s3', endpoint_url=endpoint, region_name='auto',
                                config=Config(retries={'mode': 'standard', 'max_attempts': 4},
                                              connect_timeout=15, read_timeout=90,
                                              request_checksum_calculation='when_required',
                                              response_checksum_validation='when_required'))
        fields = client.meta.service_model.operation_model('PutObject').input_shape.members
        if not {'IfMatch', 'IfNoneMatch'} <= fields.keys():
            raise ValueError('Upgrade boto3 using tools/road_packs/requirements-publish.txt; conditional PUT is required')
        client.head_bucket(Bucket=bucket)
    except (BotoCoreError, ClientError) as error:
        raise ValueError('R2 configuration or bucket access failed; check the local AWS profile and R2 settings') from error
    return client, bucket, base


def configured_publisher():
    client, bucket, base = configured_connection()
    from botocore.exceptions import BotoCoreError, ClientError
    def run(bundle):
        try:
            publish(bundle, client, bucket, base)
        except (BotoCoreError, ClientError) as error:
            raise ValueError('R2 publication failed; active catalog was not rolled back. Retry after checking access or a concurrent publication.') from error
    return run
