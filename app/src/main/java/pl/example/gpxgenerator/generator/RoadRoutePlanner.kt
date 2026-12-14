package pl.example.gpxgenerator.generator

import pl.example.gpxgenerator.memory.RouteMemoryBudget
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.model.OsmGraphEdge
import pl.example.gpxgenerator.model.OsmRoadGraph
import java.io.IOException
import kotlin.math.cos

/** A stable projection onto one directed road segment, independent of graph ownership. */
data class RoadAnchor(val fromNodeId: Long, val toNodeId: Long, val fraction: Double,
    val point: GeoPoint, val highwayType: String, val fromPoint: GeoPoint, val toPoint: GeoPoint,
    val through: Boolean = false)

data class RoadRouteResult(
    val path: AStarResult,
    val startSnapDistanceKm: Double,
    val endSnapDistanceKm: Double,
    val snapTimeMs: Long = 0,
    val aStarTimeMs: Long = 0,
    val endAnchor: RoadAnchor? = null,
    val startAnchor: RoadAnchor? = null
)

/** Routing from coordinates on an already loaded graph; no Android or network calls. */
object RoadRoutePlanner {
    const val MAX_SNAP_DISTANCE_KM = 0.2

    fun findPath(graph: OsmRoadGraph, start: GeoPoint, end: GeoPoint,
                 maxSnapKm: Double = MAX_SNAP_DISTANCE_KM, allowedNode: ((Long) -> Boolean)? = null,
                 captureTraversals: Boolean = false, startAnchor: RoadAnchor? = null,
                 endAnchor: RoadAnchor? = null, penalty: SegmentPenalty? = null): RoadRouteResult {
        val snapStarted = System.nanoTime()
        val startSnap = startAnchor?.let { anchoredStop(graph, it, start, allowedNode) }
            ?: snap(graph, start, "Start", maxSnapKm, allowedNode)
        val endSnap = endAnchor?.let { anchoredStop(graph, it, end, allowedNode) }
            ?: snap(graph, end, "Meta", maxSnapKm, allowedNode)
        val sources = if (captureTraversals) java.util.IdentityHashMap<OsmGraphEdge, OsmGraphEdge>() else null
        val extraNodes = mutableMapOf<Long, GeoPoint>()
        val extraEdges = mutableMapOf<Long, MutableList<OsmGraphEdge>>()

        // Keep at most two virtual nodes and a few connections, without copying the base graph.
        fun nodeId(snap: RoadSnap): Long = when (snap.fraction) {
            0.0 -> snap.edge.fromNodeId
            1.0 -> snap.edge.toNodeId
            else -> {
                var id = Long.MIN_VALUE
                while (graph.nodes.containsKey(id) || extraNodes.containsKey(id)) id++
                extraNodes[id] = snap.point
                id
            }
        }

        fun connect(from: Long, to: Long, edge: OsmGraphEdge, fraction: Double) {
            val partial = edge.copy(fromNodeId = from, toNodeId = to, distanceKm = edge.distanceKm * fraction)
            sources?.put(partial, edge)
            extraEdges.getOrPut(from) { mutableListOf() }.add(partial)
        }

        val startId = nodeId(startSnap)
        val endId = nodeId(endSnap)
        if (startId in extraNodes) {
            connect(startId, startSnap.edge.toNodeId, startSnap.edge, 1.0 - startSnap.fraction)
            startSnap.reverse?.let { connect(startId, it.toNodeId, it, startSnap.fraction) }
        }
        if (endId in extraNodes) {
            connect(endSnap.edge.fromNodeId, endId, endSnap.edge, endSnap.fraction)
            endSnap.reverse?.let { connect(it.fromNodeId, endId, it, 1.0 - endSnap.fraction) }
        }

        // Two projections on the same segment need a direct partial edge, including on one-way roads.
        if (startId in extraNodes && endId in extraNodes) {
            val sameDirection = startSnap.edge.fromNodeId == endSnap.edge.fromNodeId &&
                startSnap.edge.toNodeId == endSnap.edge.toNodeId
            val oppositeDirection = startSnap.edge.fromNodeId == endSnap.edge.toNodeId &&
                startSnap.edge.toNodeId == endSnap.edge.fromNodeId
            if (sameDirection || oppositeDirection) {
                val endFraction = if (sameDirection) endSnap.fraction else 1.0 - endSnap.fraction
                val delta = endFraction - startSnap.fraction
                if (delta >= 0.0) connect(startId, endId, startSnap.edge, delta)
                else startSnap.reverse?.let { connect(startId, endId, it, -delta) }
            }
        }

        val searchStarted = System.nanoTime()
        val path = AStarRouter.findPath(graph, startId, endId, extraNodes, extraEdges, captureTraversals, sources ?: emptyMap(), penalty,
            throughStart = startAnchor?.takeIf { it.through }, throughEnd = endAnchor?.takeIf { it.through })
            ?: throw IOException("Brak połączenia między dopasowanymi punktami po drogach bocznych. Przesuń pinezki na połączone drogi.")
        val searchFinished = System.nanoTime()
        val points = path.pathPoints.filterIndexed { index, point ->
            index == 0 || point != path.pathPoints[index - 1]
        }
        fun RoadSnap.anchor() = RoadAnchor(edge.fromNodeId, edge.toNodeId, fraction, point, edge.highwayType,
            requireNotNull(graph.nodes[edge.fromNodeId]), requireNotNull(graph.nodes[edge.toNodeId]))
        return RoadRouteResult(
            path.copy(pathPoints = points), startSnap.distanceKm, endSnap.distanceKm,
            (searchStarted - snapStarted) / 1_000_000, (searchFinished - searchStarted) / 1_000_000,
            endAnchor ?: endSnap.anchor(), startAnchor ?: startSnap.anchor()
        )
    }

    private fun anchoredStop(graph: OsmRoadGraph, anchor: RoadAnchor, point: GeoPoint, allowedNode: ((Long) -> Boolean)?): RoadSnap {
        require(point == anchor.point) { "Punkt różni się od zapisanego dopasowania do drogi." }
        val edge = graph.adjacency[anchor.fromNodeId]?.firstOrNull {
            it.toNodeId == anchor.toNodeId && it.highwayType == anchor.highwayType
        } ?: throw IOException("Brak wspólnej drogi w dopasowanym punkcie. Sprawdź dane drogowe lub przesuń punkt.")
        if (graph.nodes[edge.fromNodeId] != anchor.fromPoint || graph.nodes[edge.toNodeId] != anchor.toPoint) {
            throw IOException("Niezgodna geometria drogi w dopasowanym punkcie. Wyznacz trasę ponownie.")
        }
        if (allowedNode != null && (!allowedNode(edge.fromNodeId) || !allowedNode(edge.toNodeId))) {
            throw IOException("Punkt via nie należy do połączonej sieci kolejnego etapu.")
        }
        val reverse = graph.adjacency[edge.toNodeId]?.firstOrNull { it.toNodeId == edge.fromNodeId }
        return RoadSnap(edge, reverse.takeUnless { anchor.through }, anchor.fraction, anchor.point, 0.0)
    }

    private data class RoadSnap(
        val edge: OsmGraphEdge,
        val reverse: OsmGraphEdge?,
        val fraction: Double,
        val point: GeoPoint,
        val distanceKm: Double
    )

    internal fun snapPoint(graph: OsmRoadGraph, target: GeoPoint, maxKm: Double,
                           allowedNode: (Long) -> Boolean): GeoPoint =
        snap(graph, target, "Punkt", maxKm, allowedNode).point

    private fun snap(graph: OsmRoadGraph, target: GeoPoint, label: String,
                     maxKm: Double = MAX_SNAP_DISTANCE_KM, allowedNode: ((Long) -> Boolean)? = null): RoadSnap {
        var closestEdge: OsmGraphEdge? = null
        var closestPoint: GeoPoint? = null
        var closestFraction = 0.0
        var closestDistanceSquared = Double.POSITIVE_INFINITY
        val cosLat = cos(Math.toRadians(target.latitude))

        var checkedNodes = 0
        for ((id, edges) in graph.adjacency) {
            if (checkedNodes++ and 1023 == 0) RouteMemoryBudget.check("dopasowanie punktów")
            if (allowedNode != null && !allowedNode(id)) continue
            for (edge in edges) {
                if (allowedNode != null && !allowedNode(edge.toNodeId)) continue
                val a = graph.point(edge.fromNodeId) ?: continue
                val b = graph.point(edge.toNodeId) ?: continue
                val dx = (b.longitude - a.longitude) * cosLat
                val dy = b.latitude - a.latitude
                val lengthSquared = dx * dx + dy * dy
                if (lengthSquared == 0.0) continue
                val tx = (target.longitude - a.longitude) * cosLat
                val ty = target.latitude - a.latitude
                val fraction = ((tx * dx + ty * dy) / lengthSquared).coerceIn(0.0, 1.0)
                val residualX = tx - fraction * dx
                val residualY = ty - fraction * dy
                val distanceSquared = residualX * residualX + residualY * residualY
                if (distanceSquared < closestDistanceSquared) {
                    closestEdge = edge
                    closestPoint = when (fraction) {
                        0.0 -> a
                        1.0 -> b
                        else -> GeoPoint(
                            a.latitude + fraction * (b.latitude - a.latitude),
                            a.longitude + fraction * (b.longitude - a.longitude)
                        )
                    }
                    closestFraction = fraction
                    closestDistanceSquared = distanceSquared
                }
            }
        }
        val edge = closestEdge ?: throw IOException("$label: brak dróg do dopasowania punktu.")
        val point = requireNotNull(closestPoint)
        val closestDistanceKm = target.distanceTo(point)
        if (closestDistanceKm > maxKm) {
            throw IOException("$label: brak drogi w promieniu ${(maxKm * 1000).toInt()} m. Przesuń pinezkę bliżej drogi.")
        }
        val reverse = graph.adjacency[edge.toNodeId]?.firstOrNull { it.toNodeId == edge.fromNodeId }
        return RoadSnap(edge, reverse, closestFraction, point, closestDistanceKm)
    }
}
