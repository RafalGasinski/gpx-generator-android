import io
import json
from pathlib import Path
import struct
import subprocess
import sys
import tempfile
import unittest
import zipfile

from build_pack import PackBuilder, access, direction, tile_keys

SOURCE = dict(url="https://example.org/test.osm", osmTimestamp="2026-01-01T00:00:00Z", sha256="0" * 64)
BOUNDS = (50.0, 20.0, 50.24, 20.49)


def fixture(path, work):
    builder = PackBuilder(Path(work) / "roads.sqlite", BOUNDS)
    try:
        a = (1, 501000000, 201000000)
        b = (2, 501000000, 202500000)
        c = (3, 501500000, 203000000)
        d = (4, 501200000, 201000000)
        builder.add_way(100, dict(highway="tertiary", surface="asphalt"), [a, b])
        builder.add_way(200, dict(highway="secondary", surface="gravel", oneway="-1"), [b, c])
        builder.add_way(300, dict(highway="residential", access="private", motorcycle="yes", junction="roundabout", oneway="no"), [a, d])
        builder.add_way(400, dict(highway="track", access="private"), [d, c])
        return builder.write(path, "Synthetic two-tile pack", [SOURCE])
    finally:
        builder.close()


class BuildPackTest(unittest.TestCase):
    def test_fixture_has_complete_geometry_and_original_ids_on_both_sides_of_boundary(self):
        with tempfile.TemporaryDirectory() as work:
            target = Path(work) / "test.gpxroads"
            meta = fixture(target, work)
            self.assertEqual(2, len(meta["tiles"]))
            with zipfile.ZipFile(target) as archive:
                left = archive.read("tiles/800_560.bin")
                self.assertEqual(b"GPXRD001", left[:8])
                self.assertEqual((4, 3), struct.unpack(">II", left[8:16]))
                # Node beyond the tile is retained: no clipping and no false boundary connector.
                ids = [struct.unpack(">qii", left[16 + i * 16:32 + i * 16])[0] for i in range(4)]
                self.assertEqual([1, 2, 3, 4], ids)

    def test_policy_matches_existing_router_expectations(self):
        self.assertEqual(2, direction({"oneway": "-1"}))
        self.assertEqual(1, direction({"junction": "roundabout"}))
        self.assertEqual(0, direction({"junction": "roundabout", "oneway": "no"}))
        self.assertIsNone(direction({"oneway": "reversible"}))
        self.assertEqual(1, access({"motor_vehicle": "no"}))
        self.assertEqual(0, access({"motor_vehicle": "no", "motorcycle": "yes"}))

    def test_conflicting_extracts_fail_and_failed_write_keeps_old_pack(self):
        with tempfile.TemporaryDirectory() as work:
            target = Path(work) / "existing.gpxroads"
            target.write_bytes(b"previous")
            builder = PackBuilder(Path(work) / "data.sqlite", BOUNDS)
            try:
                points = [(1, 501000000, 201000000), (2, 501000000, 201100000)]
                builder.add_way(1, {"highway": "tertiary"}, points)
                builder.add_way(1, {"highway": "tertiary"}, points)
                self.assertEqual(1, builder.count)
                with self.assertRaisesRegex(ValueError, "Conflicting"):
                    builder.add_way(1, {"highway": "tertiary", "access": "private"}, points)
                builder.tile = lambda x, y: (_ for _ in ()).throw(ValueError("simulated failure"))
                with self.assertRaises(ValueError):
                    builder.write(target, "test", [SOURCE])
                self.assertEqual(b"previous", target.read_bytes())
            finally:
                builder.close()

    def test_exclusions_and_outside_bbox_do_not_create_roads(self):
        with tempfile.TemporaryDirectory() as work:
            builder = PackBuilder(Path(work) / "data.sqlite", BOUNDS)
            try:
                inside = [(1, 501000000, 201000000), (2, 501000000, 201100000)]
                builder.add_way(1, {"highway": "motorway"}, inside)
                builder.add_way(2, {"highway": "tertiary", "oneway": "reversible"}, inside)
                builder.add_way(3, {"highway": "tertiary"}, [(3, 400000000, 100000000), (4, 400000000, 100100000)])
                self.assertEqual(0, builder.count)
                with self.assertRaisesRegex(ValueError, "empty pack"):
                    builder.write(Path(work) / "empty.gpxroads", "test", [SOURCE])
            finally:
                builder.close()

    def test_cli_reads_real_osm_xml_without_network(self):
        with tempfile.TemporaryDirectory() as work:
            source = Path(work) / "test.osm"
            source.write_text('''<osm version="0.6"><node id="1" lat="50.1" lon="20.1"/>
                <node id="2" lat="50.1" lon="20.3"/><way id="100"><nd ref="1"/><nd ref="2"/>
                <tag k="highway" v="tertiary"/><tag k="surface" v="asphalt"/></way></osm>''')
            target = Path(work) / "test.gpxroads"
            result = subprocess.run([sys.executable, str(Path(__file__).with_name("build_pack.py")), str(source),
                "--bbox", *map(str, BOUNDS), "--name", "test", "--output", str(target),
                "--source-url", SOURCE["url"]], text=True, capture_output=True)
            self.assertEqual(0, result.returncode, result.stderr)
            with zipfile.ZipFile(target) as archive:
                meta = json.loads(archive.read("manifest.json"))
                self.assertEqual(2, len(meta["tiles"]))


if __name__ == "__main__":
    unittest.main()
