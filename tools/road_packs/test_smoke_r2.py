import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

from smoke_r2 import PrefixedClient, load_local_env, prepare_bundle
from publish_r2 import publish, ACTIVE
from test_publish_r2 import FakeS3


class SmokeR2Test(unittest.TestCase):
    def test_tiny_release_and_repeat_are_confined_to_tests_without_deleting_objects(self):
        client = FakeS3()
        client.files[ACTIVE] = b'production catalog must stay unchanged'
        prefix = 'tests/r2-smoke-example'
        with tempfile.TemporaryDirectory() as work:
            bundle = Path(work)
            catalog = prepare_bundle(bundle)
            self.assertLess(sum(p['sizeBytes'] for p in catalog['packs']), 3000)
            isolated = PrefixedClient(client, prefix)
            reader = lambda base, key: client.public(base, prefix+'/'+key)
            publish(bundle, isolated, 'bucket', 'https://test.invalid/'+prefix, reader)
            writes = len(client.writes)
            publish(bundle, isolated, 'bucket', 'https://test.invalid/'+prefix, reader)
            self.assertEqual(writes, len(client.writes))
        self.assertEqual(b'production catalog must stay unchanged', client.files[ACTIVE])
        self.assertTrue(all(w['Key'].startswith(prefix+'/') for w in client.writes))
        self.assertEqual(4, len(client.writes))
        self.assertEqual(5, len(client.files))

    def test_prefix_rejects_production_paths(self):
        for prefix in ('catalog', 'releases', 'tests/r2-smoke-../catalog', 'tests/r2-smoke-example/'):
            with self.assertRaises(ValueError):
                PrefixedClient(FakeS3(), prefix)

    def test_dotenv_is_literal_and_unknown_keys_are_rejected(self):
        with tempfile.TemporaryDirectory() as work, patch.dict(os.environ, {}, clear=True):
            file = Path(work)/'.env'
            file.write_text('export R2_BUCKET="test-bucket"\nAWS_SECRET_ACCESS_KEY=literal-dollar-value\n')
            load_local_env(file)
            self.assertEqual('test-bucket', os.environ['R2_BUCKET'])
            self.assertEqual('literal-dollar-value', os.environ['AWS_SECRET_ACCESS_KEY'])
            file.write_text('UNRELATED_COMMAND=something\n')
            with self.assertRaises(ValueError):
                load_local_env(file)
