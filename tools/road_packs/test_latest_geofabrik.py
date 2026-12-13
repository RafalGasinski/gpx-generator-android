from argparse import Namespace
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import latest_geofabrik as fresh
from release_local import update_release, release_id


class LatestGeofabrikTest(unittest.TestCase):
    def test_canonical_release_id_uses_snapshot_and_explicit_revision(self):
        self.assertEqual('pl-2026-11-30-r01', release_id('2026-11-30T21:26:17Z'))
        self.assertEqual('pl-2026-11-30-r02', release_id('2026-11-30T21:26:17Z', 2))
        for invalid in (0, 100):
            with self.assertRaises(ValueError):
                release_id('2026-11-30T21:26:17Z', invalid)

    def test_listing_accepts_relative_and_absolute_dated_extracts_only(self):
        base = 'https://download.geofabrik.de/europe/poland/'
        parser = fresh.DatedExtracts(base + 'poland-latest.osm.pbf')
        parser.feed(f'<a href="poland-261206.osm.pbf"></a><a href="{base}poland-261207.osm.pbf"></a>'
                    '<a href="poland-261207.osm.pbf.md5"></a><a href="other-261208.osm.pbf"></a>'
                    '<a href="https://example.org/poland-261209.osm.pbf"></a>')
        self.assertEqual({'261206': base+'poland-261206.osm.pbf', '261207': base+'poland-261207.osm.pbf'}, parser.dates)

    def test_newest_common_date_when_some_regions_have_already_rolled_over(self):
        regions = ('poland', 'sachsen')
        features = {key: {'properties': {'urls': {'pbf': key}}} for key in regions}
        def listing(key):
            return {'261207': key+'-old', **({'261208': key+'-new'} if key == 'poland' else {})}
        with patch.object(fresh, 'REGIONS', regions), patch.object(fresh, 'dated_files', listing), \
                patch.object(fresh, 'inspect', side_effect=lambda s: dict(s, snapshotTimestamp='common')):
            self.assertEqual(['poland-old','sachsen-old'], [s['url'] for s in fresh.latest_sources(features)])
        with patch.object(fresh, 'REGIONS', regions), patch.object(fresh, 'dated_files', listing), \
                patch.object(fresh, 'inspect', side_effect=lambda s: dict(s, snapshotTimestamp=s['id'])):
            with self.assertRaisesRegex(ValueError, 'different OSM timestamps'):
                fresh.latest_sources(features)
        with patch.object(fresh, 'REGIONS', regions), patch.object(fresh, 'dated_files', side_effect=lambda key: {key:key}):
            with self.assertRaisesRegex(ValueError, 'no common dated release'):
                fresh.latest_sources(features)

    def test_check_only_build_and_repeat_use_the_snapshot_date(self):
        sources = [{'id':'poland'}]
        plan = dict(snapshot='2026-12-07T21:21:35Z', borderSnapshot='2026-11-30T21:26:17Z',
                    sourceBytes=123, sources=sources)
        with tempfile.TemporaryDirectory() as tmp, patch.object(fresh, 'latest_plan', return_value=(plan, ['r'])), \
                patch('release_local.finish_release') as build, patch('release_local.verify_bundle') as verify:
            root = Path(tmp)
            args = Namespace(output=root, check_only=True)
            update_release(args)
            build.assert_not_called()
            self.assertEqual([], list(root.iterdir()))
            args.check_only = False
            update_release(args)
            output, release, cache, work, reviewed, regions, download = build.call_args.args
            self.assertEqual((root, 'pl-2026-12-07-r01', plan, ['r'], True), (output, release, reviewed, regions, download))
            self.assertEqual('2026-12-07', cache.parent.name)
            self.assertEqual(cache.parent, work.parent)
            (root/release).mkdir()
            update_release(args)
            self.assertEqual(1, build.call_count)
            verify.assert_called_once_with(root/release, release, sources)
