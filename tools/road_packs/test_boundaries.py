import tempfile
import unittest
from pathlib import Path

import osmium
from build_boundaries import assemble_rings, validate_polygons, extract


class BoundaryBuilderTest(unittest.TestCase):
    def test_unordered_reversed_ways_are_joined_by_node_ids(self):
        rings = assemble_rings({2: [3, 2], 1: [1, 2], 4: [1, 4], 3: [3, 4]})
        self.assertEqual([[1, 2, 3, 4, 1]], rings)

    def test_open_branched_or_degenerate_geometry_is_not_repaired(self):
        for ways in ({1: [1, 2]}, {1: [1, 2], 2: [2, 3], 3: [2, 1]},
                     {1: [1, 1]}, {1: [1, 2, 1]}):
            with self.assertRaises(ValueError):
                assemble_rings(ways)

    def test_islands_and_holes_have_correct_ownership(self):
        outer = [[0, 0], [10, 0], [10, 10], [0, 10], [0, 0]]
        island = [[20, 0], [22, 0], [22, 2], [20, 2], [20, 0]]
        hole = [[2, 2], [3, 2], [3, 3], [2, 3], [2, 2]]
        polygons, bounds = validate_polygons([outer, island], [hole])
        self.assertEqual([2, 1], [len(p) for p in polygons])
        self.assertEqual((0, 0, 22, 10), bounds)

    def test_self_intersection_orphan_holes_and_overlaps_fail(self):
        square = [[0, 0], [10, 0], [10, 10], [0, 10], [0, 0]]
        bow = [[0, 0], [10, 10], [10, 0], [0, 10], [0, 0]]
        outside = [[20, 0], [22, 0], [22, 2], [20, 2], [20, 0]]
        for outers, holes in (([bow], []), ([square], [outside]), ([square, square], [])):
            with self.assertRaises(ValueError):
                validate_polygons(outers, holes)

    def source(self, root, missing_way=False, missing_node=False, nested=False):
        xml = Path(root) / 'sample.osm'
        xml.write_text('''<osm version="0.6">
          <node id="1" lat="49" lon="19"/><node id="2" lat="49" lon="21"/>
          <node id="3" lat="51" lon="21"/>'''
          + ('' if missing_node else '<node id="4" lat="51" lon="19"/>')
          + ('' if missing_way else '''<way id="10"><nd ref="1"/><nd ref="2"/><nd ref="3"/><nd ref="4"/><nd ref="1"/></way>''')
          + '''<relation id="123" version="4"><member type="%s" ref="10" role="outer"/>
          <tag k="type" v="boundary"/><tag k="boundary" v="administrative"/>
          <tag k="admin_level" v="2"/><tag k="ISO3166-1:alpha2" v="PL"/>
          <tag k="name" v="Synthetic"/></relation></osm>''' % ('relation' if nested else 'way'))
        target = Path(root) / 'sample.osm.pbf'
        header = osmium.io.Header()
        header.set('osmosis_replication_timestamp', '2026-11-30T21:26:17Z')
        with osmium.SimpleWriter(str(target), header=header) as writer:
            class Copy(osmium.SimpleHandler):
                def node(self, node): writer.add_node(node)
                def way(self, way): writer.add_way(way)
                def relation(self, relation): writer.add_relation(relation)
            Copy().apply_file(str(xml))
        return target

    def test_three_pass_extraction_from_complete_synthetic_pbf(self):
        with tempfile.TemporaryDirectory() as root:
            data, report = extract(self.source(root), 'PL')
            self.assertEqual(4, report['uniqueNodes'])
            self.assertEqual(5, report['positions'])
            self.assertEqual([19, 49], data['countries'][0]['polygons'][0][0][0])
            self.assertEqual('2026-11-30T21:26:17Z', data['snapshot'])
            self.assertEqual(4, report['relationVersion'])

    def test_missing_ways_or_nodes_fail_instead_of_using_clipped_geometry(self):
        for kwargs in ({'missing_way': True}, {'missing_node': True}, {'nested': True}):
            with tempfile.TemporaryDirectory() as root:
                with self.assertRaises(ValueError):
                    extract(self.source(root, **kwargs), 'PL')


class TravelAreaPlanTest(unittest.TestCase):
    def test_schengen_is_separate_from_eu_and_is_not_live_border_control_data(self):
        import json
        plan = json.loads((Path(__file__).parent / 'plans/travel-areas-2026-12-01.json').read_text())
        eu = set(plan['areas']['EU'])
        schengen = set(plan['areas']['SCHENGEN'])
        self.assertEqual(27, len(eu))
        self.assertEqual(29, len(schengen))
        self.assertEqual({'IS', 'LI', 'NO', 'CH'}, schengen - eu)
        self.assertEqual({'IE', 'CY'}, eu - schengen)
        self.assertTrue({'PL', 'CZ', 'SK', 'DE', 'LT'} <= schengen)
        self.assertFalse({'UA', 'BY', 'RU'} & schengen)
        self.assertEqual(['allowSchengenCrossings'], plan['plannedControls'])
