package pl.example.gpxgenerator.generator

import pl.example.gpxgenerator.memory.RouteMemoryBudget
import pl.example.gpxgenerator.memory.RoutingMemoryException
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.model.OsmRoadGraph
import pl.example.gpxgenerator.network.RoadBounds
import java.io.IOException
import java.io.InterruptedIOException
import kotlin.math.*

internal data class StageTarget(val point: GeoPoint, val helper: Boolean = false) {
    fun boundsFrom(from: GeoPoint, startsAtHelper: Boolean): RoadBounds =
        if (helper || startsAtHelper) AutomaticStages.bounds(from, point) else RoadBounds.around(from, point)
}

internal object AutomaticStages {
    const val MAX_STAGES = 24
    const val MIN_SPLIT_KM = 20.0

    /** Initial estimate only. Merged node and way counts still decide before each graph. */
    fun plan(start: GeoPoint, via: List<GeoPoint>, end: GeoPoint, heapBytes: Long): List<StageTarget> {
        require(via.size <= ViaRoutePlanner.MAX_VIA_POINTS)
        val targetKm = 90.0 * sqrt(heapBytes / (512.0 * 1048576)).coerceIn(0.45, 1.0)
        val result = mutableListOf<StageTarget>()
        var from = start
        for (to in via + end) {
            val km = from.distanceTo(to)
            val minimum = if (via.isEmpty() && km >= MIN_SPLIT_KM) 2 else 1
            val count = max(minimum, ceil(km / targetKm).toInt())
            require(count <= MAX_STAGES - result.size) { "Za dużo etapów. Wybierz krótszą trasę." }
            for (i in 1 until count) result.add(between(from, to, i.toDouble() / count))
            result.add(StageTarget(to))
            from = to
        }
        return result
    }

    /** Near a north–south or east–west line, the ordinary margin can miss the only
     * crossing of a river. Keep room for detours on the short axis of a helper leg. */
    fun bounds(from: GeoPoint, to: GeoPoint): RoadBounds {
        val base = RoadBounds.around(from, to)
        val lat = (from.latitude + to.latitude) / 2
        val lon = (from.longitude + to.longitude) / 2
        val dy = max(5.0, from.distanceTo(to) * .30) / 111.0
        val dx = dy / cos(Math.toRadians(lat)).coerceAtLeast(.1)
        return RoadBounds(min(base.minLat, lat - dy), min(base.minLon, lon - dx),
            max(base.maxLat, lat + dy), max(base.maxLon, lon + dx))
    }

    fun between(from: GeoPoint, to: GeoPoint, fraction: Double) = StageTarget(
        GeoPoint(from.latitude + fraction * (to.latitude - from.latitude),
            from.longitude + fraction * (to.longitude - from.longitude)), helper = true)

    /** The target is a search centre, never a stop. Join inside a traversable segment,
     * so the next graph can continue in the same direction without losing a junction. */
    fun routeToHelper(graph: OsmRoadGraph, from: GeoPoint, target: GeoPoint, startAnchor: RoadAnchor?,
                      withEdges: Boolean, progress: (String) -> Unit): ItineraryResult {
        progress("Szukam przelotowej drogi do połączenia etapów…")
        val scale = cos(Math.toRadians(target.latitude))
        val east = (target.longitude - from.longitude) * scale
        val north = target.latitude - from.latitude
        val length = hypot(east, north)
        // Keep only the best segment in each sector. A disconnected road must not monopolise retries.
        val anchors = arrayOfNulls<RoadAnchor>(8)
        val scores = DoubleArray(anchors.size) { Double.POSITIVE_INFINITY }
        var checked = 0
        for ((id, edges) in graph.adjacency) {
            if (checked++ and 1023 == 0) RouteMemoryBudget.check("dobór podziału trasy")
            val a = graph.point(id) ?: continue
            if (abs(a.latitude - target.latitude) > .05 || abs(a.longitude - target.longitude) * scale > .05) continue
            for (edge in edges) {
                val b = graph.point(edge.toNodeId) ?: continue
                val dx = (b.longitude - a.longitude) * scale
                val dy = b.latitude - a.latitude
                val norm = hypot(dx, dy) * length
                if (norm <= 0.0) continue
                val alignment = (dx * east + dy * north) / norm
                if (alignment < 0.25 || edge in graph.roundaboutEdges) continue
                val x = (a.longitude - target.longitude) * scale + dx / 2
                val y = a.latitude - target.latitude + dy / 2
                val distance = hypot(x, y) * 111.0
                if (distance > 4.0) continue
                val sector = ((atan2(y, x) + PI) * 4 / PI).toInt() % 8
                val score = distance + (1 - alignment) * 1.5 + when (edge.highwayType) {
                    "tertiary", "unclassified" -> 0.0
                    "secondary", "primary" -> 0.6
                    "residential", "living_street" -> 1.0
                    else -> 2.0
                }
                if (score >= scores[sector]) continue
                if (graph.adjacency[edge.toNodeId].orEmpty().none { it.toNodeId != id }) continue
                if (edges.size == 1 && graph.adjacency[edge.toNodeId].orEmpty().any { it.toNodeId == id }) continue
                scores[sector] = score
                anchors[sector] = RoadAnchor(id, edge.toNodeId, 0.5,
                    GeoPoint((a.latitude + b.latitude) / 2, (a.longitude + b.longitude) / 2),
                    edge.highwayType, a, b, through = true)
            }
        }
        // Nearby sectors can pick consecutive segments of the very same inaccessible road.
        val ranked = anchors.indices.sortedBy { scores[it] }.mapNotNull { anchors[it] }
        val candidates = ArrayList<RoadAnchor>(4)
        for (anchor in ranked) {
            if (candidates.none { it.point.distanceTo(anchor.point) < 0.75 }) candidates.add(anchor)
            if (candidates.size == 4) break
        }
        for (anchor in ranked) {
            if (candidates.size == 4) break
            if (anchor !in candidates) candidates.add(anchor)
        }
        var failure: IOException? = null
        for ((index, anchor) in candidates.withIndex()) {
            if (index > 0) progress("Szukam innego miejsca połączenia etapów…")
            try {
                return ViaRoutePlanner.findPath(graph, from, anchor.point, startAnchor = startAnchor,
                    endAnchor = anchor, captureTraversals = withEdges, onProgress = progress,
                    adaptStops = index == candidates.lastIndex && startAnchor == null)
            } catch (e: InterruptedIOException) { throw e }
            catch (e: RoutingMemoryException) { throw e }
            catch (e: IOException) { failure = e }
        }
        throw IOException("Nie znaleziono przejazdu do automatycznego podziału. Wskaż własny punkt via.", failure)
    }
}
