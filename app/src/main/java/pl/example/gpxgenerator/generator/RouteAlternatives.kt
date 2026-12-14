package pl.example.gpxgenerator.generator

import pl.example.gpxgenerator.memory.RouteMemoryBudget
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.model.OsmRoadGraph
import pl.example.gpxgenerator.network.RoadBounds
import pl.example.gpxgenerator.roadbook.RoadbookGenerator
import java.io.File
import kotlin.math.min

/** Only the original query and projections survive routing. No graph or raw road data. */
data class AlternativeRequest(
    val start: GeoPoint,
    val bounds: RoadBounds,
    val offlinePacks: List<File>?,
    val anchors: List<RoadAnchor>,
    val loop: LoopRoutePlanner.Plan? = null,
    val loopTargetIndex: Int = -1
)

internal val RouteCandidate.canFindAlternatives: Boolean
    get() = savedGpx == null && resourceWarning == null && !roadbookSuppressed && estimatedDistanceKm > 0 &&
        if (stages.isEmpty()) alternativeRequest != null
        else stages.all { it.request?.anchors?.size == 2 && it.endPathIndex in roadPoints.indices } &&
            stages.last().endPathIndex == roadPoints.lastIndex

/** Index only the track. Lookups in A* don't allocate a pair for every edge of the graph. */
internal class TrackSegments(points: List<GeoPoint>) {
    private val neighbors = HashMap<GeoPoint, MutableList<GeoPoint>>()
    private var length = 0.0

    init {
        RouteMemoryBudget.check("porównanie wariantów", points.size * 128L)
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            neighbors.getOrPut(a) { ArrayList(2) }.add(b)
            neighbors.getOrPut(b) { ArrayList(2) }.add(a)
            length += a.distanceTo(b)
        }
    }

    fun contains(a: GeoPoint, b: GeoPoint) = neighbors[a]?.contains(b) == true

    /** Shared kilometres as a fraction of the shorter track, including reverse travel. */
    fun overlap(points: List<GeoPoint>): Double {
        var total = 0.0
        var shared = 0.0
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            val km = a.distanceTo(b)
            total += km
            if (contains(a, b)) shared += km
        }
        val shorter = min(length, total)
        return if (shorter <= 0) 1.0 else (shared / shorter).coerceAtMost(1.0)
    }
}

internal object RouteAlternatives {
    const val MAX_OVERLAP = 0.70
    const val MAX_LENGTH_RATIO = 1.30

    fun find(graph: OsmRoadGraph, original: RouteCandidate, validate: (List<GeoPoint>) -> Unit,
             onProgress: (String) -> Unit = {}, stage: Boolean = false,
             withBook: Boolean = original.roadbook != null): List<RouteCandidate> {
        require(original.canFindAlternatives || (stage && original.estimatedDistanceKm == 0.0))
        val request = requireNotNull(original.alternativeRequest)
        val used = mutableListOf(TrackSegments(original.roadPoints))
        val found = ArrayList<RouteCandidate>(2)

        fun consider(route: ItineraryResult, repeated: Double? = null): Boolean {
            val path = route.path
            val points = path.pathPoints
            if (points.first() != original.start || points.last() != original.end ||
                (request.loop == null && route.viaPoints != original.viaPoints)) return false
            // A bridge or an entire compulsory leg may be shared. Filter assembled tracks later.
            if (stage) {
                if (found.any { it.roadPoints == points }) return false
            } else if (path.totalDistanceKm > original.estimatedDistanceKm * MAX_LENGTH_RATIO ||
                used.any { it.overlap(points) > MAX_OVERLAP }) return false
            validate(points)
            RouteMemoryBudget.check("przygotowanie wariantu", points.size * 80L)
            val started = System.nanoTime()
            val book = if (withBook) {
                onProgress("Przygotowanie roadbooka dla wariantu ${'B' + found.size}…")
                RoadbookGenerator.generate(graph, path, route.viaPathIndices)
            } else null
            found.add(RouteCandidate(original.start, original.end, points, original.preferences,
                path.totalDistanceKm, points.size, snapTimeMs = route.snapTimeMs, aStarTimeMs = route.aStarTimeMs,
                startSnapDistanceKm = original.startSnapDistanceKm, endSnapDistanceKm = original.endSnapDistanceKm,
                viaPoints = route.viaPoints, viaSnapDistancesKm = if (request.loop == null) original.viaSnapDistancesKm else route.viaSnapDistancesKm,
                loopTargetKm = original.loopTargetKm, loopRepeatedFraction = repeated,
                endAnchor = route.endAnchor, roadbook = book, roadbookTimeMs = if (withBook) (System.nanoTime() - started) / 1_000_000 else 0))
            if (found.size == 2) return true
            used.add(TrackSegments(points))
            return false
        }

        if (request.loop != null) {
            LoopRoutePlanner.visitAlternatives(graph, request.loop, request.loopTargetIndex, withBook, onProgress) {
                consider(it.route, it.repeatedFraction)
            }
        } else {
            // Escalate only if a mild surcharge leaves the route too similar. Never forbid a shared bridge.
            for (factor in doubleArrayOf(1.45, 1.85, 2.4)) {
                RouteMemoryBudget.check("szukanie alternatyw")
                onProgress("Szukam wariantu ${'B' + found.size}…")
                val penalty = SegmentPenalty { a, b ->
                    if (used[0].contains(a, b) || (used.size > 1 && used[1].contains(a, b))) factor else 1.0
                }
                if (consider(ViaRoutePlanner.findAlternative(graph, request.anchors, penalty, withBook))) break
            }
        }
        return if (stage) found.sortedBy { used.first().overlap(it.roadPoints) } else found
    }
}
