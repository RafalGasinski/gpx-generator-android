package pl.example.gpxgenerator.generator

import pl.example.gpxgenerator.memory.RouteMemoryBudget
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.model.OsmRoadGraph
import pl.example.gpxgenerator.memory.RoutingMemoryException
import java.io.IOException

data class ItineraryResult(val path: AStarResult, val startSnapDistanceKm: Double,
    val endSnapDistanceKm: Double, val viaPoints: List<GeoPoint>, val viaSnapDistancesKm: List<Double>,
    val snapTimeMs: Long, val aStarTimeMs: Long, val viaPathIndices: List<Int> = emptyList(), val endAnchor: RoadAnchor? = null,
    val anchors: List<RoadAnchor> = emptyList())

/** One graph, sequential legs; never concatenate different snapped via locations with a straight line. */
object ViaRoutePlanner {
    const val MAX_VIA_POINTS = 5

    fun findPath(graph: OsmRoadGraph, start: GeoPoint, end: GeoPoint, via: List<GeoPoint> = emptyList(),
                 adaptStops: Boolean = false,
                 captureTraversals: Boolean = false,
                 onProgress: (String) -> Unit = {}, startAnchor: RoadAnchor? = null,
                 endAnchor: RoadAnchor? = null): ItineraryResult {
        if (!adaptStops) return findExact(graph, start, end, via, onProgress, captureTraversals = captureTraversals, startAnchor = startAnchor, endAnchor = endAnchor)
        try { return findExact(graph, start, end, via, onProgress, captureTraversals = captureTraversals, startAnchor = startAnchor, endAnchor = endAnchor) }
        catch (e: java.io.InterruptedIOException) { throw e }
        catch (e: RoutingMemoryException) { throw e }
        catch (original: IOException) {
            onProgress("Szukam połączonych dróg w pobliżu punktów (do 1 km)...")
            val started = System.nanoTime()
            val stops = listOf(start) + via + end
            val components = RoadComponents(graph, stronglyConnected = true)
            val candidates = stops.map { components.nearby(it, 1.0) }
            val common = candidates.first().keys.filter { key -> candidates.all { key in it } }
                .sortedBy { key -> stops.indices.sumOf { i -> stops[i].distanceTo(candidates[i].getValue(key)) } }
            val preparationMs = (System.nanoTime() - started) / 1_000_000
            for (component in common.take(3)) {
                val result = try { findExact(graph, start, end, via, onProgress,
                    components.allowed(component), 1.0, captureTraversals, startAnchor, endAnchor = endAnchor) }
                    catch (e: java.io.InterruptedIOException) { throw e }
                    catch (e: RoutingMemoryException) { throw e }
                    catch (e: IOException) { continue }
                return result.copy(snapTimeMs = result.snapTimeMs + preparationMs)
            }
            throw IOException("${original.message} Nie znaleziono wspólnej przejezdnej sieci w promieniu 1 km od punktów.", original)
        }
    }

    internal fun findConstrained(graph: OsmRoadGraph, start: GeoPoint, via: List<GeoPoint>,
                                 allowedNode: (Long) -> Boolean, captureTraversals: Boolean = false, onProgress: (String) -> Unit): ItineraryResult =
        findExact(graph, start, start, via, onProgress, allowedNode, 1.0, captureTraversals)

    internal fun findAlternative(graph: OsmRoadGraph, anchors: List<RoadAnchor>, penalty: SegmentPenalty,
                                 captureTraversals: Boolean): ItineraryResult {
        require(anchors.size in 2..MAX_VIA_POINTS + 2)
        return findExact(graph, anchors.first().point, anchors.last().point,
            anchors.subList(1, anchors.lastIndex).map { it.point }, {}, captureTraversals = captureTraversals,
            fixedStops = anchors, penalty = penalty)
    }

    private fun findExact(graph: OsmRoadGraph, start: GeoPoint, end: GeoPoint, via: List<GeoPoint>,
                          onProgress: (String) -> Unit, allowedNode: ((Long) -> Boolean)? = null,
                          maxSnapKm: Double = RoadRoutePlanner.MAX_SNAP_DISTANCE_KM,
                          captureTraversals: Boolean = false, startAnchor: RoadAnchor? = null,
                          fixedStops: List<RoadAnchor>? = null, penalty: SegmentPenalty? = null,
                          endAnchor: RoadAnchor? = null): ItineraryResult {
        require(via.size <= MAX_VIA_POINTS) { "Możesz dodać maksymalnie $MAX_VIA_POINTS punktów via." }
        val stops = listOf(start) + via + end
        val points = ArrayList<GeoPoint>()
        val traversals = if (captureTraversals) ArrayList<RouteTraversal>() else null
        val snappedVia = ArrayList<GeoPoint>()
        val viaDistances = ArrayList<Double>()
        val viaIndices = ArrayList<Int>()
        var distance = 0.0
        var startSnap = 0.0
        var endSnap = 0.0
        val anchors = ArrayList<RoadAnchor>(stops.size)
        var snapMs = 0L
        var aStarMs = 0L
        for (i in 0 until stops.lastIndex) {
            if (Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException("Przerwano wyznaczanie trasy")
            onProgress("Odcinek ${i + 1}/${stops.lastIndex}: ${label(i, stops.lastIndex)} → ${label(i + 1, stops.lastIndex)}")
            val leg = try { RoadRoutePlanner.findPath(graph, stops[i], stops[i + 1], maxSnapKm, allowedNode, captureTraversals,
                fixedStops?.get(i) ?: (if (i == 0) startAnchor else null), fixedStops?.get(i + 1) ?: endAnchor.takeIf { i + 1 == stops.lastIndex }, penalty) }
                catch (e: java.io.InterruptedIOException) { throw e }
                catch (e: RoutingMemoryException) { throw e }
                catch (e: IOException) { throw IOException("${label(i, stops.lastIndex)} → ${label(i + 1, stops.lastIndex)}: ${e.message}", e) }
            val path = leg.path.pathPoints
            if (points.isNotEmpty() && points.last() != path.first()) {
                throw IOException("Nieciągłość trasy przy Via $i. Przesuń punkt na połączoną drogę.")
            }
            RouteMemoryBudget.check("łączenie odcinków trasy", (points.size.toLong() + path.size) * 8 + 64)
            val first = if (points.isEmpty()) 0 else 1
            for (j in first until path.size) points.add(path[j])
            traversals?.addAll(requireNotNull(leg.path.traversals))
            distance += leg.path.totalDistanceKm
            snapMs += leg.snapTimeMs
            aStarMs += leg.aStarTimeMs
            if (i == 0) startSnap = leg.startSnapDistanceKm
            if (i + 1 < stops.lastIndex) {
                snappedVia.add(path.last())
                viaIndices.add(points.lastIndex)
                viaDistances.add(leg.endSnapDistanceKm)
            }
            endSnap = leg.endSnapDistanceKm
            if (i == 0) anchors.add(requireNotNull(leg.startAnchor))
            anchors.add(requireNotNull(leg.endAnchor))
        }
        return ItineraryResult(AStarResult(points, distance, traversals), startSnap, endSnap, snappedVia, viaDistances, snapMs, aStarMs, viaIndices, anchors.last(), anchors)
    }

    private fun label(index: Int, last: Int) = when (index) { 0 -> "Start"; last -> "Meta"; else -> "Via $index" }
}
