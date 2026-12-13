import hashlib
import io
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

from publish_r2 import ACTIVE, publish, digest, local_bundle, public_digest
import release_local


class S3Error(Exception):
    def __init__(self, code):
        self.response = {'Error': {'Code': code}}


class FakeS3:
    def __init__(self):
        self.files = {}
        self.writes = []
        self.fail_key = None
        self.conflict = False

    def get_object(self, Bucket, Key):
        if Key not in self.files:
            raise S3Error('NoSuchKey')
        return {'Body': io.BytesIO(self.files[Key]), 'ETag': hashlib.md5(self.files[Key]).hexdigest()}

    def put_object(self, **args):
        key = args['Key']
        if key == self.fail_key:
            raise OSError('simulated outage')
        if args.get('IfNoneMatch') == '*' and key in self.files:
            raise S3Error('PreconditionFailed')
        if 'IfMatch' in args and (self.conflict or args['IfMatch'] != hashlib.md5(self.files[key]).hexdigest()):
            raise S3Error('PreconditionFailed')
        body = args['Body']
        self.files[key] = body if isinstance(body, bytes) else body.read()
        self.writes.append(args)

    def public(self, base, key):
        return digest(io.BytesIO(self.files[key]))


class PublishR2Test(unittest.TestCase):
    def test_public_read_identifies_publisher_instead_of_default_python_user_agent(self):
        with patch('publish_r2.urlopen', return_value=io.BytesIO(b'test')) as read:
            self.assertEqual((hashlib.sha256(b'test').hexdigest(), 4),
                             public_digest('https://test.invalid', 'test.gpxroads'))
        request = read.call_args.args[0]
        self.assertEqual('GPX-Generator-RoadPackPublisher/1.0', request.get_header('User-agent'))
        self.assertEqual('no-cache', request.get_header('Cache-control'))

    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.bundle = Path(self.temp.name)
        self.release = 'pl-2026-12-11-r01'
        packs = []
        for name in ('one', 'two'):
            raw = name.encode()
            path = f'releases/{self.release}/{name}.gpxroads'
            file = self.bundle / path
            file.parent.mkdir(parents=True, exist_ok=True)
            file.write_bytes(raw)
            packs.append(dict(id=name, path=path, sizeBytes=len(raw), sha256=hashlib.sha256(raw).hexdigest()))
        self.catalog = dict(release=self.release, packs=packs)
        (self.bundle/'catalog').mkdir()
        self.raw = json.dumps(self.catalog).encode()
        (self.bundle/ACTIVE).write_bytes(self.raw)
        self.s3 = FakeS3()

    def run_publish(self, public=None):
        publish(self.bundle, self.s3, 'bucket', 'https://test.invalid', public or self.s3.public)

    def test_payloads_and_archive_are_verified_before_active_catalog(self):
        self.run_publish()
        self.assertEqual([p['path'] for p in self.catalog['packs']] +
                         [f'releases/{self.release}/regions.json', ACTIVE], [p['Key'] for p in self.s3.writes])
        self.assertEqual('no-cache', self.s3.writes[-1]['CacheControl'])
        self.assertTrue(all(w.get('IfNoneMatch') == '*' for w in self.s3.writes))

    def test_retry_reuses_verified_payload_and_does_not_publish_incomplete_set(self):
        self.s3.fail_key = self.catalog['packs'][1]['path']
        with self.assertRaises(OSError):
            self.run_publish()
        self.assertNotIn(ACTIVE, self.s3.files)
        self.s3.fail_key = None
        self.run_publish()
        self.assertEqual(1, sum(w['Key'] == self.catalog['packs'][0]['path'] for w in self.s3.writes))
        count = len(self.s3.writes)
        self.run_publish()
        self.assertEqual(count, len(self.s3.writes))

    def test_existing_different_payload_is_never_overwritten(self):
        key = self.catalog['packs'][0]['path']
        self.s3.files[key] = b'wrong'
        with self.assertRaisesRegex(ValueError, 'Remote checksum'):
            self.run_publish()
        self.assertEqual(b'wrong', self.s3.files[key])
        self.assertNotIn(ACTIVE, self.s3.files)

    def test_public_payload_failure_preserves_previous_catalog(self):
        previous = json.dumps(dict(release='pl-2026-12-10-r01')).encode()
        self.s3.files[ACTIVE] = previous
        with self.assertRaisesRegex(ValueError, 'Public URL'):
            self.run_publish(lambda base, key: ('wrong', 0))
        self.assertEqual(previous, self.s3.files[ACTIVE])
        self.assertEqual(previous, next((self.bundle/'.publication-backups').glob('*.json')).read_bytes())

    def test_concurrent_catalog_change_is_not_overwritten(self):
        previous = json.dumps(dict(release='pl-2026-12-10-r01')).encode()
        self.s3.files[ACTIVE] = previous
        self.s3.conflict = True
        with self.assertRaises(S3Error):
            self.run_publish()
        self.assertEqual(previous, self.s3.files[ACTIVE])

    def test_newer_release_and_same_id_changed_catalog_are_rejected(self):
        for current in [dict(release='pl-2026-12-12-r01'), dict(self.catalog, extra=True)]:
            self.s3.files[ACTIVE] = json.dumps(current).encode()
            with self.assertRaises(ValueError):
                self.run_publish()
            self.assertEqual([], self.s3.writes)

    def test_local_corruption_and_path_escape_rejected_before_upload(self):
        path = self.bundle/self.catalog['packs'][0]['path']
        path.write_bytes(b'broken')
        with self.assertRaisesRegex(ValueError, 'Local checksum'):
            self.run_publish()
        self.assertEqual({}, self.s3.files)
        self.catalog['packs'][0]['path'] = '../outside.gpxroads'
        (self.bundle/ACTIVE).write_text(json.dumps(self.catalog))
        with self.assertRaisesRegex(ValueError, 'pack path'):
            local_bundle(self.bundle)

    def test_unrelated_permission_error_is_not_treated_as_missing_object(self):
        def denied(**_):
            raise S3Error('AccessDenied')
        self.s3.get_object = denied
        with self.assertRaises(S3Error):
            self.run_publish()
        self.assertEqual([], self.s3.writes)

    def test_update_publish_checks_configuration_before_build_then_publishes_output(self):
        order = []
        def configured():
            order.append('configure')
            return lambda path: order.append(('publish', path))
        def build(args):
            order.append('build')
            return self.bundle
        with patch('sys.argv', ['release_local.py', 'update', '--publish']), \
                patch('publish_r2.configured_publisher', side_effect=configured), \
                patch.object(release_local, 'update_release', side_effect=build):
            release_local.main()
        self.assertEqual(['configure', 'build', ('publish', self.bundle)], order)

    def test_dry_run_never_loads_credentials_and_still_validates_bundle(self):
        with patch('sys.argv', ['release_local.py', 'publish', str(self.bundle), '--dry-run']), \
                patch('publish_r2.configured_publisher') as configure, \
                patch.object(release_local, 'verify_bundle') as verify:
            release_local.main()
        configure.assert_not_called()
        verify.assert_called_once_with(self.bundle)

    def test_check_only_with_publish_fails_before_network_or_build(self):
        with patch('sys.argv', ['release_local.py', 'update', '--check-only', '--publish']), \
                patch('publish_r2.configured_publisher') as configure, \
                patch.object(release_local, 'update_release') as update:
            with self.assertRaises(SystemExit) as result:
                release_local.main()
        self.assertEqual(1, result.exception.code)
        configure.assert_not_called()
        update.assert_not_called()
