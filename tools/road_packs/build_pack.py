#!/usr/bin/env python3
"""Build an indexed .gpxroads archive from reference-complete OSM extracts.

Preparation runs on a computer, never on the phone. SQLite bounds the staging
memory; pyosmium's node-location index uses a temporary disk file. No HTTP calls.
"""
import argparse
from datetime import datetime, timezone
import hashlib
import io
import json
import math
from pathlib import Path
import sqlite3
import struct
import tempfile
import zipfile

HIGHWAYS = ("secondary", "secondary_link", "tertiary", "tertiary_link",
            "unclassified", "residential", "track", "living_street")
SCALE = 10_000_000
TILE_E7 = 2_500_000  # 0.25 degrees, globally aligned
MAGIC = b"GPXRD002"


def direction(tags):
    value = tags.get("oneway")
    if value in ("yes", "1", "true"):
        return 1
    if value in ("no", "0", "false"):
        return 0
    if value == "-1":
        return 2
    if value is None:
        return 1 if tags.get("junction") == "roundabout" else 0
    return None


def access(tags):
    value = next((tags[key] for key in ("motorcycle", "motor_vehicle", "vehicle", "access") if key in tags), None)
    return 0 if value in (None, "yes", "permissive", "designated", "official", "discouraged") else 1


def tile_keys(bounds):
    south, west, north, east = bounds
    for y in range(max(0, math.floor((south + 90) * 4)), min(719, math.floor((north + 90) * 4)) + 1):
        for x in range(max(0, math.floor((west + 180) * 4)), min(1439, math.floor((east + 180) * 4)) + 1):
            yield x, y


def grid_digest(grid):
    return hashlib.sha256(json.dumps(grid, sort_keys=True, separators=(',', ':')).encode()).hexdigest()


class PackBuilder:
    def __init__(self, database, bounds):
        self.bounds = bounds
        self.db = sqlite3.connect(str(database))
        self.db.execute("PRAGMA journal_mode=OFF")
        self.db.execute("PRAGMA cache_size=-16384")
        self.db.execute("CREATE TABLE ways (id INTEGER PRIMARY KEY, data BLOB NOT NULL)")
        self.db.execute("CREATE TABLE tiles (x INTEGER, y INTEGER, way_id INTEGER, PRIMARY KEY(x,y,way_id)) WITHOUT ROWID")
        self.count = 0

    def add_way(self, way_id, tags, points):
        highway = tags.get("highway")
        if highway not in HIGHWAYS:
            return
        route_direction = direction(tags)
        if route_direction is None or len(points) < 2:
            return
        if way_id <= 0 or any(node_id <= 0 or not (-90 * SCALE <= lat <= 90 * SCALE and -180 * SCALE <= lon <= 180 * SCALE)
                              for node_id, lat, lon in points):
            raise ValueError("Invalid OSM IDs or coordinates")
        road_bounds = (min(p[1] for p in points) / SCALE, min(p[2] for p in points) / SCALE,
                       max(p[1] for p in points) / SCALE, max(p[2] for p in points) / SCALE)
        s, w, n, e = self.bounds
        rs, rw, rn, re = road_bounds
        if rs > n or rn < s or rw > e or re < w:
            return
        surface = tags.get("surface")
        surface_bytes = surface.encode("utf-8") if surface is not None else None
        if surface_bytes is not None and len(surface_bytes) > 1024:
            raise ValueError("Surface value too long")
        # Staging payload includes coordinates with each reference; final tiles deduplicate nodes.
        record = struct.pack(">qBBBBH", way_id, HIGHWAYS.index(highway), route_direction,
                             access(tags), int(tags.get("junction") == "roundabout"), 65535 if surface_bytes is None else len(surface_bytes))
        record += surface_bytes or b""
        record += struct.pack(">I", len(points))
        record += b"".join(struct.pack(">qii", *point) for point in points)
        old = self.db.execute("SELECT data FROM ways WHERE id=?", (way_id,)).fetchone()
        if old:
            if old[0] != record:
                raise ValueError("Conflicting way %s across extracts: use consistent snapshots" % way_id)
            return
        self.db.execute("INSERT INTO ways VALUES (?,?)", (way_id, record))
        clipped = max(s, rs), max(w, rw), min(n, rn), min(e, re)
        self.db.executemany("INSERT INTO tiles VALUES (?,?,?)", ((x, y, way_id) for x, y in tile_keys(clipped)))
        self.count += 1
        if self.count % 10000 == 0:
            self.db.commit()
            print("Staged %s roads" % self.count, flush=True)

    def tile(self, x, y):
        nodes = {}
        roads = []
        for (record,) in self.db.execute("SELECT w.data FROM tiles t JOIN ways w ON w.id=t.way_id WHERE t.x=? AND t.y=? ORDER BY w.id", (x, y)):
            stream = io.BytesIO(record)
            way_id, highway, route_direction, route_access, roundabout, length = struct.unpack(">qBBBBH", stream.read(14))
            surface = None if length == 65535 else stream.read(length)
            (count,) = struct.unpack(">I", stream.read(4))
            refs = []
            for _ in range(count):
                node_id, lat, lon = struct.unpack(">qii", stream.read(16))
                old = nodes.setdefault(node_id, (lat, lon))
                if old != (lat, lon):
                    raise ValueError("Conflicting node %s" % node_id)
                refs.append(node_id)
            roads.append((way_id, highway, route_direction, route_access, roundabout, surface, refs))
        if len(nodes) > 250000 or len(roads) > 50000:
            raise ValueError("Tile exceeds phone memory guard; use a future smaller-grid format")
        out = io.BytesIO()
        out.write(MAGIC)
        out.write(struct.pack(">II", len(nodes), len(roads)))
        for node_id, (lat, lon) in sorted(nodes.items()):
            out.write(struct.pack(">qii", node_id, lat, lon))
        for way_id, highway, route_direction, route_access, roundabout, surface, refs in roads:
            out.write(struct.pack(">qBBBBH", way_id, highway, route_direction, route_access, roundabout,
                                  65535 if surface is None else len(surface)))
            out.write(surface or b"")
            out.write(struct.pack(">I", len(refs)))
            for ref in refs:
                out.write(struct.pack(">q", ref))
        return out.getvalue(), len(nodes), len(roads)

    def write(self, target, name, sources, *, grid=None):
        if not self.count:
            raise ValueError("No matching roads; refusing to publish an empty pack")
        self.db.commit()
        target = Path(target)
        target.parent.mkdir(parents=True, exist_ok=True)
        # Same filesystem: a failed build must not replace an existing complete pack.
        with tempfile.NamedTemporaryFile(dir=target.parent, suffix=".part", delete=False) as temporary:
            temporary_path = Path(temporary.name)
        try:
            tiles = []
            with zipfile.ZipFile(temporary_path, "w", zipfile.ZIP_DEFLATED, compresslevel=6) as archive:
                keys = tile_keys(self.bounds) if grid is None else sorted({
                    xy for pack in grid['packs'] for xy in tile_keys(pack['bounds'])})
                for x, y in keys:
                    payload, nodes, ways = self.tile(x, y)
                    path = "tiles/%s_%s.bin" % (x, y)
                    archive.writestr(path, payload)
                    tiles.append(dict(x=x, y=y, path=path, bytes=len(payload), nodes=nodes, ways=ways,
                                      sha256=hashlib.sha256(payload).hexdigest()))
                s, w, n, e = self.bounds
                manifest = dict(format="gpx-generator-road-pack", version=2, name=name,
                                bounds=dict(minLat=s, minLon=w, maxLat=n, maxLon=e), tileSizeE7=TILE_E7,
                                createdAt=datetime.now(timezone.utc).isoformat(), sources=sources, tiles=tiles,
                                license="ODbL-1.0", attribution="© OpenStreetMap contributors",
                                licenseUrl="https://www.openstreetmap.org/copyright")
                if grid is not None:
                    manifest.update(format='gpx-generator-tile-store', version=3,
                                    gridSha256=grid_digest(grid))
                archive.writestr("manifest.json", json.dumps(manifest, ensure_ascii=False, separators=(",", ":")))
            temporary_path.replace(target)
            return manifest
        finally:
            temporary_path.unlink(missing_ok=True)

    def close(self):
        self.db.close()


def file_sha256(path):
    digest = hashlib.sha256()
    with Path(path).open("rb") as source:
        for chunk in iter(lambda: source.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("inputs", nargs="+", type=Path, help="OSM PBF or OSM XML with complete way references")
    parser.add_argument("--bbox", nargs=4, type=float, required=True, metavar=("SOUTH", "WEST", "NORTH", "EAST"),
                        help="Declared complete coverage. Input extracts must actually cover this rectangle.")
    parser.add_argument("--name", required=True)
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--source-url", action="append", required=True, help="One public data source URL per input, in the same order")
    args = parser.parse_args()
    s, w, n, e = args.bbox
    if not all(map(math.isfinite, args.bbox)) or not (-90 <= s < n <= 90 and -180 <= w < e <= 180):
        parser.error("Invalid bbox")
    if len(args.source_url) != len(args.inputs) or len(list(tile_keys(args.bbox))) > 5000:
        parser.error("Supply one source URL per input; maximum 5000 tiles per pack")
    try:
        import osmium
    except ImportError:
        parser.error("Install tools/road_packs/requirements.txt in a Python >=3.9 virtual environment")
    sources = []
    with tempfile.TemporaryDirectory(prefix="gpx-road-build-") as work:
        builder = PackBuilder(Path(work) / "roads.sqlite", args.bbox)
        try:
            class Handler(osmium.SimpleHandler):
                def way(self, way):
                    tags = dict(way.tags)
                    if tags.get("highway") not in HIGHWAYS:
                        return
                    if any(not ref.location.valid() for ref in way.nodes):
                        raise ValueError("Missing nodes for OSM way %s: use reference-complete inputs" % way.id)
                    points = [(ref.ref, ref.location.y, ref.location.x) for ref in way.nodes]
                    builder.add_way(way.id, tags, points)
            for i, (path, url) in enumerate(zip(args.inputs, args.source_url)):
                print("Reading %s" % path, flush=True)
                with osmium.io.Reader(str(path)) as reader:
                    timestamp = reader.header().get("osmosis_replication_timestamp")
                sources.append(dict(url=url, osmTimestamp=timestamp or "unknown", sha256=file_sha256(path)))
                Handler().apply_file(str(path), locations=True, idx="sparse_file_array,%s" % (Path(work) / ("nodes-%s.idx" % i)))
            manifest = builder.write(args.output, args.name, sources)
            print(json.dumps(dict(file=str(args.output), bytes=args.output.stat().st_size,
                                  uniqueWays=builder.count, tiles=len(manifest["tiles"])), indent=2))
        finally:
            builder.close()


if __name__ == "__main__":
    main()
