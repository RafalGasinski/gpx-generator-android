import unittest
import json

from shapely.geometry import LineString, box, shape
from shapely.ops import unary_union

from plan_border_coverage import (BORDERS, PLANS, border_tile_ids, classify_cells, make_plan,
                                  reference_grid, region_membership, tile_box)
from compare_coverage import rectangle
from edge_coverage import certified_rectangles
from plan_poland import key


class BorderCoverageTest(unittest.TestCase):
    def test_exact_grid_edges_do_not_add_an_extra_ring(self):
        x, y = 800, 560
        cells = border_tile_ids(tile_box(x, y), 2)
        self.assertEqual({(i, j) for i in range(x-2, x+3) for j in range(y-2, y+3)}, cells)

    def test_mixed_tile_is_not_advertised_as_a_complete_rectangle(self):
        a, b = tile_box(800, 560), tile_box(801, 560)
        edge = box(20.25, 50, 20.30, 50.25)
        allowed = a.union(edge)
        sources = a.union(box(20.25, 50, 20.35, 50.25))
        full, partial = classify_cells([(800, 560), (801, 560), (802, 560)], allowed, sources)
        self.assertEqual([(800, 560)], full)
        self.assertEqual([(801, 560)], partial)
        self.assertFalse(sources.covers(b))

    def test_hole_inside_allowed_territory_fails_even_if_all_corners_are_covered(self):
        cell = tile_box(800, 560)
        sources = cell.difference(box(20.10, 50.10, 20.11, 50.11))
        with self.assertRaisesRegex(ValueError, 'Source gap.*800,560'):
            classify_cells([(800, 560)], cell, sources)

    def test_edge_masks_cover_both_sides_of_a_hole_without_claiming_it(self):
        tile = box(20, 50, 20.25, 50.25)
        gap = box(20.10, 50.10, 20.15, 50.15)
        source = tile.difference(gap)
        land = tile.difference(gap.buffer(.015))
        masks = certified_rectangles(tile, land, source)
        area = unary_union([rectangle(b) for b in masks])
        self.assertTrue(source.covers(area))
        self.assertTrue(area.covers(land))
        self.assertFalse(area.covers(gap.centroid))
        with self.assertRaisesRegex(ValueError, 'Missing source coverage'):
            certified_rectangles(tile, tile, source)

    def test_diagonal_edge_is_certified_after_rounding(self):
        tile = box(20, 50, 20.25, 50.25)
        line = LineString([(19.98, 50.01), (20.27, 50.22)])
        source, land = line.buffer(.04), line.buffer(.013)
        masks = certified_rectangles(tile, land, source)
        self.assertGreater(len(masks), 1)
        union = unary_union([rectangle(b) for b in masks])
        self.assertTrue(union.covers(land.intersection(tile)))
        self.assertTrue(source.covers(union))

    def test_shared_province_tiles_and_outer_ring_are_reachable(self):
        regions = [dict(id='west', packIds=[key(19, 50), key(20, 50)]),
                   dict(id='east', packIds=[key(20, 50), key(21, 50)])]
        tiles = [(800, 560), (800, 559), (807, 561)]
        members = region_membership(regions, tiles, 2)
        self.assertEqual(set(tiles[:2]), set(members['west']))
        self.assertEqual(set(tiles), set(members['east']))
        with self.assertRaisesRegex(ValueError, 'unreachable'):
            region_membership(regions, tiles + [(900, 590)], 2)

    def test_reference_rectangles_preserve_holes_and_each_province_selection(self):
        block = {(x, y) for x in range(800, 804) for y in range(560, 564)}
        hole = (801, 561)
        full = block - {hole}
        west = {tile for tile in full if tile[0] <= 802}
        east = {tile for tile in full if tile[0] >= 801}
        plan = dict(fullSourceTiles=sorted(full), partialSourceTiles=[hole],
                    regionTiles={'west': sorted(west | {hole}), 'east': sorted(east | {hole})})
        grid = reference_grid(plan, [dict(id=r, name=r) for r in ('west', 'east')])
        bounds = {p['id']: rectangle(p['bounds']) for p in grid['packs']}
        for region, expected in zip(grid['regions'], (west, east)):
            actual = unary_union([bounds[k] for k in region['packIds']])
            self.assertTrue(actual.equals(unary_union([tile_box(*k) for k in expected])))
            self.assertFalse(actual.covers(tile_box(*hole).centroid))


INDEX = PLANS.parents[2] / '.artifacts/production/geofabrik-index-grid-v1.json'


@unittest.skipUnless(INDEX.is_file(), 'requires the locally archived Geofabrik index')
class RealBorderCoverageTest(unittest.TestCase):
    def test_pilot_covers_reference_and_four_border_queries_and_excludes_distant_areas(self):
        plan = make_plan(INDEX, PLANS / 'poland-grid-v1.json', PLANS / 'geofabrik-sources-2026-11-30.json', BORDERS, 2)
        self.assertEqual(4_451_786_509, plan['sourceBytes'])
        self.assertEqual({'poland', 'berlin', 'brandenburg', 'mecklenburg-vorpommern', 'sachsen',
                          'czech-republic', 'slovakia', 'lithuania'}, {s['id'] for s in plan['sources']})
        full, partial = set(plan['fullSourceTiles']), set(plan['partialSourceTiles'])
        self.assertTrue(partial)
        self.assertTrue(full.isdisjoint(partial))
        self.assertEqual(16, len(plan['regionTiles']))
        self.assertEqual(full | partial, set().union(*map(set, plan['regionTiles'].values())))
        area = unary_union([tile_box(x, y) for x, y in full])
        for query in [box(19.09, 49.64, 20.15, 50.04), box(18.7, 49.4, 19.1, 49.65),
                      box(14.95, 51.05, 15.1, 51.25), box(18.45, 49.65, 18.75, 49.8),
                      box(23.1, 54.0, 23.7, 54.45)]:
            self.assertTrue(area.covers(query), query)
        all_tiles = unary_union([tile_box(x, y) for x, y in full | partial])
        polish = json.loads((BORDERS / 'pl.boundaries.json').read_bytes())['countries'][0]
        self.assertTrue(all_tiles.covers(shape({'type': 'MultiPolygon', 'coordinates': polish['polygons']})))
        self.assertTrue(all_tiles.covers(tile_box(800, 560)))
        self.assertFalse(all_tiles.intersects(box(12.95, 55.55, 13.05, 55.65)))  # Malmö
        self.assertFalse(all_tiles.intersects(box(19.01, 47.42, 19.06, 47.50)))  # Budapest
        self.assertFalse(all_tiles.intersects(box(30.49, 50.44, 30.52, 50.46)))  # Kyiv
