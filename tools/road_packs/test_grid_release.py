import copy
import hashlib
import json
from pathlib import Path
import tempfile
import unittest
import zipfile

from build_grid_release import catalog_from_parent
from build_pack import PackBuilder
from check_edge_roads import differences
from plan_poland import make_plan, cells, buffered, key, NAMES

FIXTURE=Path(__file__).resolve().parents[2]/'app/src/test/resources/roadpacks/two-tiles-v2.gpxroads'
PLAN=dict(planVersion=1,packFormatVersion=2,requiredSourceBounds=[50,20,50.24,20.49],
    packs=[dict(id='west',name='West',bounds=[50,20,50.24,20.25]),
           dict(id='east',name='East',bounds=[50,20.25,50.24,20.49])],
    regions=[dict(id='region',name='Region',packIds=['west','east']),
             dict(id='other',name='Other',packIds=['east'])])


class GridReleaseTest(unittest.TestCase):
    def test_build_keeps_exact_tile_payloads_and_real_sizes_hashes_shared_refs(self):
        with tempfile.TemporaryDirectory() as work, zipfile.ZipFile(FIXTURE) as parent:
            catalog=catalog_from_parent(FIXTURE,PLAN,work,'pl-test')
            self.assertEqual(2,len(catalog['packs']))
            self.assertEqual(['east'],catalog['regions'][1]['packIds'])
            for item in catalog['packs']:
                file=Path(work)/item['path']
                self.assertEqual(file.stat().st_size,item['sizeBytes'])
                self.assertEqual(hashlib.sha256(file.read_bytes()).hexdigest(),item['sha256'])
                with zipfile.ZipFile(file) as child:
                    meta=json.loads(child.read('manifest.json'))
                    for tile in meta['tiles']:
                        self.assertEqual(parent.read(tile['path']),child.read(tile['path']))
            with self.assertRaises(ValueError):
                catalog_from_parent(FIXTURE,PLAN,work,'pl-test')

    def test_private_store_binds_partial_coverage_and_preserves_binary_roads(self):
        plan = copy.deepcopy(PLAN)
        plan['packFormatVersion'] = 3
        for item in plan['packs']:
            item['coverage'] = [item['bounds'].copy()]
        plan['packs'][0]['coverage'][0][3] = 20.2
        with tempfile.TemporaryDirectory() as work:
            root = Path(work)
            store = root/'store.zip'
            builder = PackBuilder(root/'roads.sqlite', plan['requiredSourceBounds'])
            try:
                points = [(1, 501000000, 201000000), (2, 501000000, 203000000)]
                builder.add_way(101, {'highway': 'tertiary'}, points)
                builder.write(store, 'Test', [], grid=plan)
                original = builder.tile(800, 560)[0]
                builder.add_way(102, {'highway': 'residential'}, points)
                modified = builder.tile(800, 560)[0]
                self.assertEqual([102], list(differences(original, modified, [[50,20,50.2,20.2]])))
                self.assertEqual([], list(differences(original, modified, [[50,20,50.05,20.2]])))
            finally:
                builder.close()
            catalog = catalog_from_parent(store, plan, root, 'edges')
            west = catalog['packs'][0]
            with zipfile.ZipFile(root/west['path']) as pack:
                manifest = json.loads(pack.read('manifest.json'))
                self.assertEqual('gpx-generator-road-pack', manifest['format'])
                self.assertEqual(3, manifest['version'])
                self.assertEqual(manifest['coverage'], west['coverage'])
                self.assertEqual(20.2, west['coverage'][0]['maxLon'])
                self.assertEqual(original, pack.read('tiles/800_560.bin'))
            plan['packs'][0]['coverage'] = [plan['packs'][0]['bounds']]
            with self.assertRaisesRegex(ValueError, 'different coverage grid'):
                catalog_from_parent(store, plan, root/'forged', 'edges')

    def test_incomplete_source_and_invalid_plan_never_publish_catalog(self):
        cases=[]
        value=copy.deepcopy(PLAN);value['requiredSourceBounds'][0]=49;cases.append(value)
        value=copy.deepcopy(PLAN);value['regions'][0]['packIds']=['missing'];cases.append(value)
        value=copy.deepcopy(PLAN);value['packs'][0]['id']='../../x';cases.append(value)
        for plan in cases:
            with tempfile.TemporaryDirectory() as work:
                with self.assertRaises(ValueError):
                    catalog_from_parent(FIXTURE,plan,work,'pl-test')
                self.assertFalse((Path(work)/'catalog/regions.json').exists())

    def test_poland_plan_covers_all_buffered_regions_with_shared_stable_grid(self):
        features=[]
        for name in NAMES:
            features.append(dict(properties=dict(parent='poland',id=name.replace('_','-')),
                geometry=dict(type='Polygon',coordinates=[[[19.1,50.1],[20.1,50.1],[20.1,51.1],[19.1,51.1],[19.1,50.1]]])))
        plan=make_plan(dict(features=features))
        self.assertEqual(16,len(plan['regions']))
        self.assertEqual(9,len(plan['packs']))
        self.assertEqual(9,len(plan['regions'][0]['packIds']))
        self.assertEqual(len(plan['packs']),len({p['id'] for p in plan['packs']}))
        self.assertEqual(16*9,sum(len(r['packIds']) for r in plan['regions']))
        self.assertIn(key(19,50),{p['id'] for p in plan['packs']})

    def test_grid_padding_matches_routing_bounds_minimum_and_margin(self):
        self.assertEqual((49.97,19.97,50.03,20.03),buffered([50,20,50,20]))
        self.assertIn((20,51),cells([50,19,51,20]))
