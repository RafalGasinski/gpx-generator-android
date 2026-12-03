import json
from pathlib import Path
import unittest
from urllib.parse import urlparse

from plan_poland import cells,key

ROOT=Path(__file__).resolve().parent


class CommittedPlanTest(unittest.TestCase):
    def test_committed_grid_and_shared_region_references_are_complete(self):
        plan=json.loads((ROOT/'plans/poland-grid-v1.json').read_text())
        self.assertEqual(16,len(plan['regions']))
        identifiers={p['id'] for p in plan['packs']}
        self.assertEqual(len(plan['packs']),len(identifiers))
        for p in plan['packs']:
            south,west,north,east=p['bounds']
            self.assertEqual(1,north-south)
            self.assertEqual(1,east-west)
            self.assertEqual(key(west,south),p['id'])
        for region in plan['regions']:
            expected={key(x,y) for x,y in cells(region['routingBounds'])}
            self.assertEqual(expected,set(region['packIds']))
            self.assertTrue(expected<=identifiers)
        south,west,north,east=plan['requiredSourceBounds']
        expected={key(x,y) for x in range(west,east) for y in range(south,north)}
        self.assertEqual(expected,identifiers)

    def test_reviewed_sources_match_grid_and_share_one_dated_snapshot(self):
        plan=json.loads((ROOT/'plans/poland-grid-v1.json').read_text())
        sources=json.loads((ROOT/'plans/geofabrik-sources-2026-11-30.json').read_text())
        self.assertEqual(plan['requiredSourceBounds'],sources['bounds'])
        self.assertEqual(1,len({s['snapshotTimestamp'] for s in sources['sources']}))
        self.assertEqual(len(sources['sources']),len({s['id'] for s in sources['sources']}))
        for source in sources['sources']:
            self.assertEqual('download.geofabrik.de',urlparse(source['url']).hostname)
            self.assertTrue(source['url'].endswith('-261130.osm.pbf'))
            self.assertEqual(32,len(source['md5']))
            self.assertGreater(source['bytes'],0)
