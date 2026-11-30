import hashlib
import io
import json
from pathlib import Path
import struct
import tempfile
import unittest
import zipfile

from upgrade_roundabouts import upgrade

FIXTURE = Path(__file__).resolve().parents[2] / 'app/src/test/resources/roadpacks/two-tiles.gpxroads'
SOURCE = 'https://example.org/interpreter?data=roundabout-query'


class UpgradeRoundaboutsTest(unittest.TestCase):
    def index(self, work, remark=None):
        path = Path(work) / 'index.json'
        data = dict(osm3s=dict(timestamp_osm_base='2026-11-29T00:00:00Z'),
                    elements=[dict(type='way', id=300)])
        if remark:
            data['remark'] = remark
        path.write_text(json.dumps(data))
        return path

    def test_migration_only_inserts_flags_and_preserves_geometry_and_routing_bytes(self):
        with tempfile.TemporaryDirectory() as work:
            target = Path(work) / 'new.gpxroads'
            self.assertEqual(1, upgrade(FIXTURE, self.index(work), target, SOURCE))
            with zipfile.ZipFile(FIXTURE) as old, zipfile.ZipFile(target) as new:
                meta = json.loads(new.read('manifest.json'))
                self.assertEqual(2, meta['version'])
                self.assertEqual(SOURCE, meta['sources'][-1]['url'])
                for tile in meta['tiles']:
                    raw = new.read(tile['path'])
                    self.assertEqual(hashlib.sha256(raw).hexdigest(), tile['sha256'])
                    inp, restored = io.BytesIO(raw), io.BytesIO()
                    self.assertEqual(b'GPXRD002', inp.read(8))
                    counts = inp.read(8)
                    nodes, ways = struct.unpack('>II', counts)
                    restored.write(b'GPXRD001' + counts + inp.read(nodes * 16))
                    for _ in range(ways):
                        header = inp.read(11)
                        way_id = struct.unpack('>q', header[:8])[0]
                        self.assertEqual(int(way_id == 300), inp.read(1)[0])
                        restored.write(header)
                        length = inp.read(2)
                        restored.write(length)
                        size = struct.unpack('>H', length)[0]
                        if size != 65535:
                            restored.write(inp.read(size))
                        count = inp.read(4)
                        restored.write(count + inp.read(struct.unpack('>I', count)[0] * 8))
                    self.assertEqual(b'', inp.read())
                    self.assertEqual(old.read(tile['path']), restored.getvalue())

    def test_failed_query_does_not_replace_previous_pack(self):
        with tempfile.TemporaryDirectory() as work:
            target = Path(work) / 'new.gpxroads'
            target.write_bytes(b'previous')
            with self.assertRaises(ValueError):
                upgrade(FIXTURE, self.index(work, remark='timeout'), target, SOURCE)
            self.assertEqual(b'previous', target.read_bytes())
