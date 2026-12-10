"""Build the bundled settlement index from local Geofabrik extracts. See README.md."""
import argparse
import gzip
import json
import math
import sqlite3
import tempfile
import unicodedata
from pathlib import Path

import osmium
from shapely import STRtree, contains_xy, prepare
from shapely.geometry import MultiPolygon, Point, Polygon, box, shape
from shapely.ops import unary_union

ROOT = Path(__file__).resolve().parents[2]
SOURCES = {
    "PL": ["poland"], "CZ": ["czech-republic"], "SK": ["slovakia"], "LT": ["lithuania"],
    "DE": ["berlin", "brandenburg", "mecklenburg-vorpommern", "sachsen", "sachsen-anhalt",
           "thueringen", "oberfranken", "oberpfalz", "niederbayern", "oberbayern"],
}
KINDS = ["city", "town", "village", "hamlet"]


def key(name):
    value = unicodedata.normalize("NFD", name.lower().replace("ł", "l").replace("ß", "ss"))
    return "".join(c for c in value if not unicodedata.combining(c))


def distinguish_names(db, country):
    towns = db.execute("SELECT name, lat, lon FROM places WHERE country=? AND kind <= 1",
                       (country,)).fetchall()
    if not towns:
        return
    # Longitude degrees are shorter than latitude degrees in the coverage area.
    tree = STRtree([Point(lon * 0.62, lat) for _, lat, lon in towns])
    duplicates = db.execute("""SELECT term, id, lat, lon FROM places WHERE country=? AND district=''
        AND term IN (SELECT term FROM places WHERE country=? GROUP BY term HAVING count(*)>1)""",
                            (country, country)).fetchall()
    for term, osm_id, lat, lon in duplicates:
        town, town_lat, town_lon = towns[tree.nearest(Point(lon * 0.62, lat))]
        if key(town) != term and ((lon - town_lon) * 0.62)**2 + (lat - town_lat)**2 < 30000**2:
            db.execute("UPDATE places SET district=? WHERE term=? AND id=?",
                       ("okolice " + town, term, osm_id))


def add_pack_display_regions(db, plan, index):
    # Use extraction polygons for display grouping, keeping routing selections intact.
    names = {r["id"]: r["name"] for r in plan["regions"]}
    regions = [(names[f["properties"]["id"]], shape(f["geometry"]))
               for f in index["features"] if f["properties"].get("parent") == "poland"]
    if len(regions) != 16:
        raise ValueError("Expected 16 Polish extraction polygons")
    db.execute("DROP TABLE IF EXISTS pack_display_regions")
    db.execute("CREATE TABLE pack_display_regions(pack TEXT PRIMARY KEY, region TEXT) WITHOUT ROWID")
    cells = {}
    for pack in plan["packs"]:
        south, west, north, east = pack["bounds"]
        for size in (1, 2, 4):
            for y in range(round((south + 90) * 4), round((north + 90) * 4), size):
                for x in range(round((west + 180) * 4), round((east + 180) * 4), size):
                    cells[f"pl-x{x:04d}-y{y:04d}-s{size:02d}"] = box(x / 4 - 180, y / 4 - 90,
                                                                 (x + size) / 4 - 180, (y + size) / 4 - 90)
    for identifier, cell in cells.items():
        overlaps = [(name, polygon.intersection(cell)) for name, polygon in regions]
        scores = [(name, part.area * math.cos(math.radians(part.centroid.y)) if not part.is_empty else 0)
                  for name, part in overlaps]
        name, area = max(scores, key=lambda row: row[1])
        if area == 0:
            name = min(regions, key=lambda row: row[1].distance(cell))[0]
        db.execute("INSERT INTO pack_display_regions VALUES (?,?)", (identifier, name))


def build(sources, grid, output, region_index):
    plan = json.loads(grid.read_text())
    cells = sorted({tuple(b) for p in plan["packs"]
                    for b in p.get("coverage", [p["bounds"]])})
    coverage = unary_union([box(w, s, e, n) for s, w, n, e in cells])
    with tempfile.TemporaryDirectory() as work:
        dbfile = Path(work) / "places.db"
        db = sqlite3.connect(dbfile)
        db.execute("CREATE TABLE pack_regions(pack TEXT, region TEXT, PRIMARY KEY(pack,region)) WITHOUT ROWID")
        db.executemany("INSERT INTO pack_regions VALUES(?,?)",
                       ((pack, region["name"]) for region in plan["regions"] for pack in region["packIds"]))
        add_pack_display_regions(db, plan, json.loads(
            region_index.read_bytes()))
        db.execute("CREATE TABLE cells(south REAL, west REAL, north REAL, east REAL)")
        db.executemany("INSERT INTO cells VALUES(?,?,?,?)", cells)
        db.execute("""CREATE TABLE places(id INTEGER NOT NULL, term TEXT NOT NULL, name TEXT, district TEXT,
                      country TEXT, kind INTEGER, population INTEGER, lat INTEGER, lon INTEGER, PRIMARY KEY(term,id)) WITHOUT ROWID""")
        for country, names in SOURCES.items():
            boundary = ROOT / f"app/src/main/assets/borders/{country.lower()}.boundaries.json"
            rings = json.loads(boundary.read_text())["countries"][0]["polygons"]
            region = MultiPolygon([Polygon(shell, holes) for shell, *holes in rings]).intersection(coverage)
            prepare(region)
            for name in names:
                print(name, flush=True)
                nodes = osmium.FileProcessor(sources / (name + ".osm.pbf"), osmium.osm.NODE)
                for node in nodes.with_filter(osmium.filter.KeyFilter("place")):
                    tags = node.tags
                    kind, label = tags.get("place"), tags.get("name")
                    if kind not in KINDS or not label:
                        continue
                    lat, lon = node.location.lat, node.location.lon
                    if not contains_xy(region, lon, lat):
                        continue
                    district = tags.get("is_in:municipality") or tags.get("is_in:county") or tags.get("is_in:state") or ""
                    population = (tags.get("population") or "").replace(" ", "")
                    db.execute("INSERT OR IGNORE INTO places VALUES(?,?,?,?,?,?,?,?,?)",
                               (node.id, key(label), label, district, country, KINDS.index(kind),
                                int(population) if population.isascii() and population.isdigit() else 0, round(lat * 100000), round(lon * 100000)))
            distinguish_names(db, country)
        db.commit()
        db.execute("VACUUM")
        print(db.execute("SELECT country,count(*) FROM places GROUP BY country").fetchall(), flush=True)
        db.commit()
        db.close()
        output.parent.mkdir(parents=True, exist_ok=True)
        tmp = output.with_suffix(".tmp")
        tmp.write_bytes(gzip.compress(dbfile.read_bytes(), compresslevel=9, mtime=0))
        tmp.replace(output)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("sources", type=Path)
    parser.add_argument("--grid", type=Path, default=ROOT / "tools/road_packs/plans/poland-grid-v1.json")
    parser.add_argument("--region-index", type=Path, default=ROOT / ".artifacts/production/geofabrik-index-grid-v1.json")
    parser.add_argument("--output", type=Path, default=ROOT / "app/src/main/assets/places/settlements.db.gz")
    args = parser.parse_args()
    build(args.sources, args.grid, args.output, args.region_index)
