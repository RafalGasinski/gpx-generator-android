package pl.example.gpxgenerator.borders

import pl.example.gpxgenerator.model.GeoPoint
import kotlin.math.abs
import kotlin.math.hypot

/** Geometry classification only, not a statement about legal border crossings. */
enum class PointCountryRelation { INSIDE, OUTSIDE, BOUNDARY }
enum class SegmentCountryRelation { INSIDE, OUTSIDE, TOUCHES_BOUNDARY, UNKNOWN_COUNTRY }

/** Closed WGS84 ring, packed longitude/latitude pairs. No wrapping across the dateline.
 * Polygon topology must be validated by the producer; winding order is irrelevant.
 */
class BoundaryRing(coordinates: DoubleArray) {
    private val xy = coordinates.copyOf()
    private val minX: Double
    private val maxX: Double
    private val minY: Double
    private val maxY: Double
    private val edgeIndex: LatitudeEdgeIndex
    init {
        require(xy.size >= 8 && xy.size % 2 == 0) { "Pierścień granicy musi mieć co najmniej 4 punkty." }
        require(xy[0] == xy[xy.size-2] && xy[1] == xy.last()) { "Niezamknięty pierścień granicy." }
        var west=180.0; var east=-180.0; var south=90.0; var north=-90.0; var area=0.0
        for (i in xy.indices step 2) {
            require(xy[i].isFinite() && xy[i+1].isFinite() && xy[i] in -180.0..180.0 && xy[i+1] in -90.0..90.0)
            west=minOf(west,xy[i]);east=maxOf(east,xy[i]);south=minOf(south,xy[i+1]);north=maxOf(north,xy[i+1])
            if (i+3 < xy.size) {
                require(abs(xy[i+2]-xy[i]) <= 180.0) { "Granice przecinające południk 180° wymagają wcześniejszego podziału." }
                area+=(xy[i]-xy[0])*(xy[i+3]-xy[1])-(xy[i+2]-xy[0])*(xy[i+1]-xy[1])
            }
        }
        require(abs(area)>1e-16 && east>west && north>south) { "Zdegenerowany pierścień granicy." }
        minX=west;maxX=east;minY=south;maxY=north
        edgeIndex = LatitudeEdgeIndex(xy, south, north)
    }

    internal fun locate(x: Double,y: Double): PointCountryRelation {
        if (x<minX-EPS || x>maxX+EPS || y<minY-EPS || y>maxY+EPS) return PointCountryRelation.OUTSIDE
        var inside=false
        visitEdges(y, y) { i ->
            val ax=xy[i];val ay=xy[i+1];val bx=xy[i+2];val by=xy[i+3]
            val length=hypot(bx-ax,by-ay)
            if (length==0.0) return@visitEdges
            if (abs(cross(x-ax,y-ay,bx-ax,by-ay))<=EPS*length &&
                x>=minOf(ax,bx)-EPS && x<=maxOf(ax,bx)+EPS && y>=minOf(ay,by)-EPS && y<=maxOf(ay,by)+EPS) {
                return PointCountryRelation.BOUNDARY
            }
            if ((ay>y)!=(by>y) && x<(bx-ax)*(y-ay)/(by-ay)+ax) inside=!inside
        }
        return if (inside) PointCountryRelation.INSIDE else PointCountryRelation.OUTSIDE
    }

    internal fun intersections(ax: Double,ay: Double,bx: Double,by: Double,cuts: MutableList<Double>) {
        if (maxOf(ax,bx)<minX-EPS || minOf(ax,bx)>maxX+EPS || maxOf(ay,by)<minY-EPS || minOf(ay,by)>maxY+EPS) return
        val ux=bx-ax;val uy=by-ay;val u2=ux*ux+uy*uy
        if (u2==0.0) return
        visitEdges(minOf(ay, by), maxOf(ay, by)) { i ->
            val px=xy[i];val py=xy[i+1];val qx=xy[i+2];val qy=xy[i+3]
            if (maxOf(ax,bx)<minOf(px,qx)-EPS || minOf(ax,bx)>maxOf(px,qx)+EPS ||
                maxOf(ay,by)<minOf(py,qy)-EPS || minOf(ay,by)>maxOf(py,qy)+EPS) return@visitEdges
            val vx=qx-px;val vy=qy-py;val det=cross(ux,uy,vx,vy)
            if (abs(det)<=1e-14*hypot(ux,uy)*hypot(vx,vy)) {
                if (abs(cross(px-ax,py-ay,ux,uy))<=EPS*hypot(ux,uy)) {
                    val t1=((px-ax)*ux+(py-ay)*uy)/u2
                    val t2=((qx-ax)*ux+(qy-ay)*uy)/u2
                    if (maxOf(t1,t2)>=0 && minOf(t1,t2)<=1) {
                        cuts.add(minOf(t1,t2).coerceIn(0.0,1.0));cuts.add(maxOf(t1,t2).coerceIn(0.0,1.0))
                    }
                }
            } else {
                val t=cross(px-ax,py-ay,vx,vy)/det
                val s=cross(px-ax,py-ay,ux,uy)/det
                if (t in -1e-12..1.000000000001 && s in -1e-12..1.000000000001) cuts.add(t.coerceIn(0.0,1.0))
            }
        }
    }
    /** Conservative candidate test: false proves the box contains no boundary segment. */
    internal fun mayIntersectBox(west: Double, south: Double, east: Double, north: Double): Boolean {
        if (east < minX - EPS || west > maxX + EPS || north < minY - EPS || south > maxY + EPS) return false
        visitEdges(south, north) { i ->
            if (maxOf(xy[i], xy[i + 2]) >= west - EPS && minOf(xy[i], xy[i + 2]) <= east + EPS &&
                maxOf(xy[i + 1], xy[i + 3]) >= south - EPS && minOf(xy[i + 1], xy[i + 3]) <= north + EPS) return true
        }
        return false
    }

    /** True when a boundary segment passes through the open interior of the rectangle.
     * Clip its parameter interval on both axes. Contact along the box edge needs no road data.
     */
    internal fun crossesBoxInterior(w: Double, s: Double, e: Double, n: Double): Boolean {
        if (e <= minX || w >= maxX || n <= minY || s >= maxY) return false
        visitEdges(s, n) { i ->
            val x = xy[i]; val y = xy[i + 1]
            val x2 = xy[i + 2]; val y2 = xy[i + 3]
            if (maxOf(x, x2) <= w || minOf(x, x2) >= e ||
                maxOf(y, y2) <= s || minOf(y, y2) >= n) return@visitEdges
            var enter = 0.0
            var leave = 1.0
            if (x != x2) {
                val a = (w - x) / (x2 - x); val b = (e - x) / (x2 - x)
                enter = maxOf(enter, minOf(a, b)); leave = minOf(leave, maxOf(a, b))
            }
            if (y != y2) {
                val a = (s - y) / (y2 - y); val b = (n - y) / (y2 - y)
                enter = maxOf(enter, minOf(a, b)); leave = minOf(leave, maxOf(a, b))
            }
            if (enter < leave) return true
        }
        return false
    }

    /** Latitude bands retain the original edges; no simplified geometry or per-query sets. */
    private inline fun visitEdges(south: Double, north: Double, visit: (Int) -> Unit) {
        val first = edgeIndex.row(south)
        val last = edgeIndex.row(north)
        for (row in first..last) {
            for (slot in edgeIndex.offsets[row] until edgeIndex.offsets[row + 1]) {
                val edge = edgeIndex.edges[slot]
                // An edge spanning several queried bands is visited only once.
                if (row == maxOf(first, edgeIndex.firstRows[edge / 2])) visit(edge)
            }
        }
    }

    private fun cross(ax: Double,ay: Double,bx: Double,by: Double)=ax*by-ay*bx
    companion object { private const val EPS=1e-10 }
}

class BoundaryPolygon(val outer: BoundaryRing, holes: List<BoundaryRing> = emptyList()) {
    val holes: List<BoundaryRing> = holes.toList()
    internal fun locate(x: Double,y: Double): PointCountryRelation {
        val outerResult=outer.locate(x,y)
        if (outerResult!=PointCountryRelation.INSIDE) return outerResult
        for (hole in holes) when (hole.locate(x,y)) {
            PointCountryRelation.INSIDE -> return PointCountryRelation.OUTSIDE
            PointCountryRelation.BOUNDARY -> return PointCountryRelation.BOUNDARY
            else -> Unit
        }
        return PointCountryRelation.INSIDE
    }
}

class CountryBoundary(val code: String, val name: String, polygons: List<BoundaryPolygon>) {
    val polygons=polygons.toList()
    init { require(Regex("[A-Z]{2}").matches(code) && name.isNotBlank() && polygons.isNotEmpty()) }
    fun locate(point: GeoPoint): PointCountryRelation {
        valid(point)
        var boundary=false
        for (polygon in polygons) when (polygon.locate(point.longitude,point.latitude)) {
            PointCountryRelation.INSIDE -> return PointCountryRelation.INSIDE
            PointCountryRelation.BOUNDARY -> boundary=true
            else -> Unit
        }
        return if (boundary) PointCountryRelation.BOUNDARY else PointCountryRelation.OUTSIDE
    }
    fun segment(from: GeoPoint,to: GeoPoint): SegmentCountryRelation {
        valid(from);valid(to)
        require(abs(from.longitude-to.longitude)<=180) { "Odcinek przecinający południk 180° wymaga wcześniejszego podziału." }
        val a=locate(from);val b=locate(to)
        if (a==PointCountryRelation.OUTSIDE || b==PointCountryRelation.OUTSIDE) return SegmentCountryRelation.OUTSIDE
        if (from==to) return if (a==PointCountryRelation.BOUNDARY) SegmentCountryRelation.TOUCHES_BOUNDARY else SegmentCountryRelation.INSIDE
        val cuts=ArrayList<Double>();cuts.add(0.0);cuts.add(1.0)
        for (polygon in polygons) {
            polygon.outer.intersections(from.longitude,from.latitude,to.longitude,to.latitude,cuts)
            for (ring in polygon.holes) ring.intersections(from.longitude,from.latitude,to.longitude,to.latitude,cuts)
        }
        cuts.sort()
        var touched=a==PointCountryRelation.BOUNDARY || b==PointCountryRelation.BOUNDARY || cuts.size>2
        for (i in 1 until cuts.size) {
            if (cuts[i]-cuts[i-1]<=1e-12) continue
            val t=(cuts[i]+cuts[i-1])/2
            val midpoint=GeoPoint(from.latitude+(to.latitude-from.latitude)*t,from.longitude+(to.longitude-from.longitude)*t)
            when (locate(midpoint)) {
                PointCountryRelation.OUTSIDE -> return SegmentCountryRelation.OUTSIDE
                PointCountryRelation.BOUNDARY -> touched=true
                else -> Unit
            }
        }
        return if (touched) SegmentCountryRelation.TOUCHES_BOUNDARY else SegmentCountryRelation.INSIDE
    }
    internal fun overlapsArea(w: Double, s: Double, e: Double, n: Double): Boolean {
        if (locate(GeoPoint((s + n) / 2, (w + e) / 2)) != PointCountryRelation.OUTSIDE) return true
        return polygons.any { p -> p.outer.crossesBoxInterior(w, s, e, n) ||
            p.holes.any { it.crossesBoxInterior(w, s, e, n) } }
    }

    /** Null means the box may touch any boundary, including a hole entirely inside it. */
    internal fun uniformBox(west: Double, south: Double, east: Double, north: Double): Boolean? {
        for (polygon in polygons) {
            if (polygon.outer.mayIntersectBox(west, south, east, north)) return null
            for (hole in polygon.holes) if (hole.mayIntersectBox(west, south, east, north)) return null
        }
        return when (locate(GeoPoint((south + north) / 2, (west + east) / 2))) {
            PointCountryRelation.INSIDE -> true
            PointCountryRelation.OUTSIDE -> false
            PointCountryRelation.BOUNDARY -> null
        }
    }

    private fun valid(p: GeoPoint) { require(p.latitude.isFinite() && p.longitude.isFinite() && p.latitude in -90.0..90.0 && p.longitude in -180.0..180.0) }
}

data class CountryLocation(val inside: Set<String>,val boundary: Set<String>) {
    val unambiguousInterior: String? get() = inside.singleOrNull()?.takeIf { boundary.isEmpty() }
}
class CountryBoundaries(countries: List<CountryBoundary>) {
    private val byCode=countries.associateBy { it.code }.also { require(it.size==countries.size) }
    fun country(code: String): CountryBoundary? = byCode[code]
    fun locate(point: GeoPoint): CountryLocation {
        val inside=linkedSetOf<String>();val boundary=linkedSetOf<String>()
        for ((code,country) in byCode) when (country.locate(point)) {
            PointCountryRelation.INSIDE -> inside.add(code)
            PointCountryRelation.BOUNDARY -> boundary.add(code)
            else -> Unit
        }
        return CountryLocation(inside,boundary)
    }
    fun segment(code: String,from: GeoPoint,to: GeoPoint): SegmentCountryRelation =
        byCode[code]?.segment(from,to) ?: SegmentCountryRelation.UNKNOWN_COUNTRY
}

/** Compact bounded index. Pathological long edges fall back to one band. */
private class LatitudeEdgeIndex(xy: DoubleArray, private val south: Double, private val north: Double) {
    private var rowCount = if (xy.size < 128) 1 else 1024
    val offsets: IntArray
    val edges: IntArray
    val firstRows = IntArray(xy.size / 2 - 1)

    init {
        val count = firstRows.size
        var references = 0L
        for (i in 0 until count) {
            references += row(maxOf(xy[i * 2 + 1], xy[i * 2 + 3]) + EPS) -
                row(minOf(xy[i * 2 + 1], xy[i * 2 + 3]) - EPS) + 1
        }
        // Bound memory independently of vertex distribution (at most eight refs per edge).
        if (references > maxOf(4096L, count.toLong() * 8)) rowCount = 1
        val counts = IntArray(rowCount)
        for (i in 0 until count) {
            val first = row(minOf(xy[i * 2 + 1], xy[i * 2 + 3]) - EPS)
            val last = row(maxOf(xy[i * 2 + 1], xy[i * 2 + 3]) + EPS)
            firstRows[i] = first
            for (r in first..last) counts[r]++
        }
        offsets = IntArray(rowCount + 1)
        for (r in 0 until rowCount) offsets[r + 1] = offsets[r] + counts[r]
        edges = IntArray(offsets.last())
        val cursor = offsets.copyOf()
        for (i in 0 until count) {
            val last = row(maxOf(xy[i * 2 + 1], xy[i * 2 + 3]) + EPS)
            for (r in firstRows[i]..last) edges[cursor[r]++] = i * 2
        }
    }

    fun row(latitude: Double): Int =
        (((latitude - south) / (north - south)) * rowCount).toInt().coerceIn(0, rowCount - 1)

    companion object { private const val EPS = 1e-10 }
}
