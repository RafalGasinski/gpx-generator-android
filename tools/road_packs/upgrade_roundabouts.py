#!/usr/bin/env python3
"""Enrich a v1 pack with roundabout IDs from a complete Overpass bbox query.

Offline conversion only. The caller must query the WHOLE pack bbox with
[out:json];way["junction"="roundabout"](south,west,north,east);out ids;
and supply its actual URL. Geometry, order, access and direction are preserved.
This is a migration helper, not a substitute for regenerating from current PBF.
"""
import argparse
from datetime import datetime, timezone
import hashlib
import io
import json
from pathlib import Path
import struct
import zipfile


def upgrade(source, index_file, target, source_url):
    index_bytes = Path(index_file).read_bytes()
    index = json.loads(index_bytes)
    if index.get("remark") or not index.get("elements") or not source_url.startswith("https://"):
        raise ValueError("Incomplete/failed roundabout index or invalid source URL")
    timestamp = index["osm3s"]["timestamp_osm_base"]
    roundabouts = {element["id"] for element in index["elements"] if element["type"] == "way"}
    temporary = Path(str(target) + ".tmp")
    matched = set()
    try:
        with zipfile.ZipFile(source) as original, zipfile.ZipFile(temporary, "w", zipfile.ZIP_DEFLATED, compresslevel=6) as out:
            meta = json.loads(original.read("manifest.json"))
            if meta["version"] != 1:
                raise ValueError("Migration requires a v1 pack")
            for tile in meta["tiles"]:
                raw = original.read(tile["path"])
                if len(raw) != tile["bytes"] or hashlib.sha256(raw).hexdigest() != tile["sha256"]:
                    raise ValueError("Invalid tile checksum")
                inp, payload = io.BytesIO(raw), io.BytesIO()
                if inp.read(8) != b"GPXRD001":
                    raise ValueError("Invalid v1 tile")
                counts = inp.read(8)
                nodes, ways = struct.unpack(">II", counts)
                payload.write(b"GPXRD002" + counts + inp.read(nodes * 16))
                for _ in range(ways):
                    header = inp.read(11)  # id, highway, direction, access
                    way_id = struct.unpack(">q", header[:8])[0]
                    is_roundabout = way_id in roundabouts
                    if is_roundabout:
                        matched.add(way_id)
                    payload.write(header + bytes([int(is_roundabout)]))
                    length_bytes = inp.read(2)
                    length = struct.unpack(">H", length_bytes)[0]
                    payload.write(length_bytes)
                    if length != 65535:
                        payload.write(inp.read(length))
                    count_bytes = inp.read(4)
                    count = struct.unpack(">I", count_bytes)[0]
                    payload.write(count_bytes + inp.read(count * 8))
                if inp.read():
                    raise ValueError("Trailing tile data")
                data = payload.getvalue()
                tile.update(bytes=len(data), sha256=hashlib.sha256(data).hexdigest())
                out.writestr(tile["path"], data)
            if not matched:
                raise ValueError("No roundabouts matched; check query coverage")
            meta["version"] = 2
            meta["createdAt"] = datetime.now(timezone.utc).isoformat()
            meta["sources"].append(dict(url=source_url, osmTimestamp=timestamp,
                sha256=hashlib.sha256(index_bytes).hexdigest()))
            out.writestr("manifest.json", json.dumps(meta, ensure_ascii=False, separators=(",", ":")))
        temporary.replace(target)
        return len(matched)
    finally:
        temporary.unlink(missing_ok=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("index", type=Path)
    parser.add_argument("target", type=Path)
    parser.add_argument("--source-url", required=True)
    args = parser.parse_args()
    print("Enriched roundabout ways:", upgrade(args.source, args.index, args.target, args.source_url))
