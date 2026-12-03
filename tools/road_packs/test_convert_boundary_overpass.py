import json
from pathlib import Path
import tempfile
import unittest
from convert_boundary_overpass import convert
from build_boundaries import extract


class BoundaryOverpassTest(unittest.TestCase):
    def fixture(self):
        return {'osm3s': {'timestamp_osm_base': '2026-11-30T21:26:17Z'}, 'elements': [
            {'type': 'relation', 'id': 12, 'version': 3,
             'tags': {'ISO3166-1:alpha2': 'DE', 'name': 'Synthetic', 'boundary': 'administrative', 'admin_level': '2', 'type': 'boundary'},
             'members': [{'type': 'way', 'ref': 10, 'role': 'outer'}]},
            {'type': 'way', 'id': 10, 'nodes': [1,2,3,4,1],
             'geometry': [{'lon':x,'lat':y} for x,y in [(10,50),(11,50),(11,51),(10,51),(10,50)]]}]}

    def test_roundtrip_converts_geometry_and_preserves_known_snapshot(self):
        with tempfile.TemporaryDirectory() as root:
            root = Path(root)
            response = root/'response.json';response.write_text(json.dumps(self.fixture()))
            query = root/'query.txt';query.write_text('[out:json];relation(12);out geom;')
            output = root/'boundary.osm.pbf'
            report = convert(response,query,output)
            self.assertFalse(report['historical'])
            dataset, geometry = extract(output,'DE')
            self.assertEqual('2026-11-30T21:26:17Z',dataset['snapshot'])
            self.assertEqual(4,geometry['uniqueNodes'])
            self.assertEqual(3,geometry['relationVersion'])

    def test_server_errors_and_incomplete_geometry_are_rejected(self):
        for change in ('error','coordinates','future'):
            with tempfile.TemporaryDirectory() as root:
                root = Path(root)
                data = self.fixture()
                if change == 'error': data['remark'] = 'out of memory'
                if change == 'coordinates': data['elements'][1]['geometry'].pop()
                query = root/'query.txt'
                query.write_text('[date:"2026-12-01T00:00:00Z"];out geom;' if change == 'future' else 'out geom;')
                response = root/'response.json';response.write_text(json.dumps(data))
                with self.assertRaises(ValueError): convert(response,query,root/'out.osm.pbf')
