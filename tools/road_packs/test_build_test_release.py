import json
from pathlib import Path
import tempfile
import unittest
import zipfile

from build_test_release import build_release, read_tile

FIXTURE = Path(__file__).resolve().parents[2] / 'app/src/test/resources/roadpacks/two-tiles-v2.gpxroads'
PLANS = [('west','West',(50.0,20.0,50.24,20.16)),('center','Center',(50.0,20.16,50.24,20.24)),
         ('east','East',(50.0,20.24,50.24,20.49))]


def records(file):
    found = {}
    with zipfile.ZipFile(file) as z:
        m = json.loads(z.read('manifest.json'))
        for tile in m['tiles']:
            for key,tags,points in read_tile(z.read(tile['path'])):
                value = (tags,points)
                if key in found:
                    assert found[key] == value
                found[key] = value
    return found


class BuildTestReleaseTest(unittest.TestCase):
    def test_adjacent_regions_preserve_union_geometry_access_direction_roundabouts(self):
        with tempfile.TemporaryDirectory() as work:
            meta = build_release(FIXTURE,work,plans=PLANS)
            self.assertEqual(3,len(meta['packs']))
            combined = {}
            for pack in meta['packs']:
                file = Path(work) / pack['path']
                combined.update(records(file))
                self.assertEqual(file.stat().st_size,pack['sizeBytes'])
                import hashlib
                self.assertEqual(hashlib.sha256(file.read_bytes()).hexdigest(),pack['sha256'])
            self.assertEqual(records(FIXTURE),combined)
            self.assertTrue((Path(work)/'catalog/regions.json').is_file())

    def test_cannot_declare_coverage_beyond_source(self):
        with tempfile.TemporaryDirectory() as work:
            with self.assertRaises(ValueError):
                build_release(FIXTURE,work,plans=[('outside','Outside',(49.0,20.0,50.0,21.0))])
            self.assertFalse((Path(work)/'catalog/regions.json').exists())
