"""Conservative rectangular coverage of routable land in a partial 0.25 degree tile."""
import math

from shapely.geometry import box
from shapely.ops import unary_union
from shapely.prepared import prep

E7 = 10_000_000


def certified_rectangles(tile, territory, footprint):
    land = tile.intersection(territory)
    source = prep(footprint.intersection(tile))
    if land.area == 0 or not source.covers(land):
        raise ValueError(f'Missing source coverage for road territory at {tile.bounds}')
    bounds = [round(v * E7) for v in tile.bounds]
    result = []

    def as_box(coords):
        return box(*(v / E7 for v in coords))

    def fit(part, depth):
        if part.area == 0:
            return
        x, y, east, north = part.bounds
        rect = [math.floor(x*E7), math.floor(y*E7), math.ceil(east*E7), math.ceil(north*E7)]
        if source.covers(as_box(rect)):
            # Keep as much margin as the actual sources allow for rectangular route queries.
            for i in (0, 2, 1, 3):
                start = rect[i]
                direction = -1 if i < 2 else 1
                lo, hi = 0, abs(bounds[i] - start)
                while lo < hi:
                    mid = (lo + hi + 1) // 2
                    rect[i] = start + direction * mid
                    if source.covers(as_box(rect)):
                        lo = mid
                    else:
                        hi = mid - 1
                rect[i] = start + direction * lo
            candidate = as_box(rect)
            if not any(r.covers(candidate) for r in result):
                result[:] = [r for r in result if not candidate.covers(r)]
                result.append(candidate)
            return
        if depth >= 40:
            raise ValueError(f'Cannot certify source bounds at E7 precision: {part.bounds}')
        if east - x >= north - y:
            mid = (x + east) / 2
            halves = (box(x, y, mid, north), box(mid, y, east, north))
        else:
            mid = (y + north) / 2
            halves = (box(x, y, east, mid), box(x, mid, east, north))
        for half in halves:
            fit(part.intersection(half), depth + 1)

    fit(land, 0)
    if not unary_union(result).covers(land) or not all(source.covers(r) for r in result):
        raise ValueError('Coverage does not preserve all eligible land inside the source footprint')
    if len(result) > 1024:
        raise ValueError('Too many coverage rectangles in a single tile')
    return sorted([s, w, n, e] for w, s, e, n in (r.bounds for r in result))
