package pl.example.gpxgenerator.generator

import pl.example.gpxgenerator.memory.RouteMemoryBudget
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.model.OsmRoadGraph
import pl.example.gpxgenerator.model.OsmGraphEdge
import pl.example.gpxgenerator.memory.QueueGrowthGuard
import java.util.PriorityQueue
import kotlin.math.cos
import kotlin.math.sqrt

data class AStarResult(
    val pathPoints: List<GeoPoint>,
    val totalDistanceKm: Double,
    val traversals: List<RouteTraversal>? = null
)

private data class NodeScore(val nodeId: Long, val fScore: Double) : Comparable<NodeScore> {
    override fun compareTo(other: NodeScore): Int = fScore.compareTo(other.fScore)
}

/** Optional surcharge on already ridden segments. The graph and actual distances stay unchanged. */
fun interface SegmentPenalty {
    fun multiplier(from: GeoPoint, to: GeoPoint): Double
}

object AStarRouter {

    fun findPath(
        graph: OsmRoadGraph,
        startNodeId: Long,
        endNodeId: Long,
        extraNodes: Map<Long, GeoPoint> = emptyMap(),
        extraEdges: Map<Long, List<OsmGraphEdge>> = emptyMap(),
        captureTraversals: Boolean = false,
        sourceEdges: Map<OsmGraphEdge, OsmGraphEdge> = emptyMap(),
        penalty: SegmentPenalty? = null,
        throughStart: RoadAnchor? = null,
        throughEnd: RoadAnchor? = null
    ): AStarResult? {
        val targetPoint = extraNodes[endNodeId] ?: graph.nodes[endNodeId] ?: return null
        val startPoint = extraNodes[startNodeId] ?: graph.nodes[startNodeId] ?: return null

        val avgLatRad = Math.toRadians((startPoint.latitude + targetPoint.latitude) / 2.0)
        val cosAvgLat = cos(avgLatRad)

        val targetLat = targetPoint.latitude
        val targetLon = targetPoint.longitude

        RouteMemoryBudget.check("A*", 64 * 1024L)
        val queueGrowth = QueueGrowthGuard("kolejka A*")
        val state = RoutingState()
        val selectedEdges = if (captureTraversals) HashMap<Long, OsmGraphEdge>() else null

        val openSet = PriorityQueue<NodeScore>()

        state.start(startNodeId)
        val initialH = fastFlatDistanceKm(startPoint.latitude, startPoint.longitude, targetLat, targetLon, cosAvgLat)
        openSet.add(NodeScore(startNodeId, initialH))

        var iterations = 0
        while (openSet.isNotEmpty()) {
            if (iterations++ and 255 == 0) RouteMemoryBudget.check("wyszukiwanie A*", 64 * 1024L)
            val current = openSet.poll() ?: break
            val currNodeId = current.nodeId

            if (currNodeId == endNodeId) {
                return reconstructPath(graph, state, endNodeId, extraNodes, selectedEdges, sourceEdges)
            }

            if (state.isClosed(currNodeId)) continue
            state.close(currNodeId)
            val currentG = state.cost(currNodeId)

            // A helper splits a directed edge. Do not ride that same edge backwards
            // immediately before arrival or after departure at the virtual midpoint.
            val outgoing = graph.adjacency[currNodeId].orEmpty()
            val baseEdges = when {
                throughStart != null && currNodeId == throughStart.toNodeId -> outgoing.filterNot { it.toNodeId == throughStart.fromNodeId }
                throughEnd != null && currNodeId == throughEnd.toNodeId -> outgoing.filterNot { it.toNodeId == throughEnd.fromNodeId }
                else -> outgoing
            }
            val edges = extraEdges[currNodeId]?.let { baseEdges + it } ?: baseEdges
            val from = if (penalty != null) graph.point(currNodeId) ?: extraNodes[currNodeId] else null
            for (edge in edges) {
                val neighborId = edge.toNodeId
                if (state.isClosed(neighborId)) continue

                val cost = if (penalty != null && from != null) {
                    val to = graph.point(neighborId) ?: extraNodes[neighborId] ?: continue
                    edge.weightedCost * penalty.multiplier(from, to)
                } else edge.weightedCost
                val tentativeG = currentG + cost

                if (tentativeG < state.cost(neighborId)) {
                    state.improve(neighborId,tentativeG,edge.fromNodeId,edge.distanceKm)
                    if (selectedEdges != null) {
                        if (selectedEdges.size and 1023 == 0) {
                            RouteMemoryBudget.check("historia krawędzi roadbooka", (selectedEdges.size + 1024L) * 64)
                        }
                        selectedEdges[neighborId] = edge
                    }

                    val neighborPoint = extraNodes[neighborId] ?: graph.nodes[neighborId]
                    if (neighborPoint != null) {
                        val h = fastFlatDistanceKm(neighborPoint.latitude, neighborPoint.longitude, targetLat, targetLon, cosAvgLat)
                        queueGrowth.beforeInsert(openSet.size)
                        openSet.add(NodeScore(neighborId, tentativeG + h))
                    }
                }
            }
        }

        return null
    }

    private fun reconstructPath(
        graph: OsmRoadGraph,
        state: RoutingState,
        endNodeId: Long,
        extraNodes: Map<Long, GeoPoint>,
        selectedEdges: Map<Long, OsmGraphEdge>?,
        sourceEdges: Map<OsmGraphEdge, OsmGraphEdge>
    ): AStarResult {
        val points = ArrayList<GeoPoint>()
        val traversals = selectedEdges?.let { ArrayList<RouteTraversal>() }
        var curr = endNodeId
        var totalDistKm = 0.0
        while (true) {
            if (points.size and 1023 == 0) RouteMemoryBudget.check("odtwarzanie trasy",64 * 1024L)
            (extraNodes[curr] ?: graph.nodes[curr])?.let { points.add(it) }
            totalDistKm += state.distance(curr)
            if (!state.hasParent(curr)) break
            if (traversals != null) {
                val edge = requireNotNull(selectedEdges?.get(curr))
                val from = requireNotNull(extraNodes[edge.fromNodeId] ?: graph.nodes[edge.fromNodeId])
                val to = requireNotNull(extraNodes[edge.toNodeId] ?: graph.nodes[edge.toNodeId])
                traversals.add(RouteTraversal(edge, sourceEdges[edge] ?: edge, from, to))
            }
            curr = state.parent(curr)
        }
        points.reverse()
        traversals?.reverse()
        return AStarResult(points,totalDistKm,traversals)
    }

    private fun fastFlatDistanceKm(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double,
        cosAvgLat: Double
    ): Double {
        val dLat = (lat2 - lat1) * 111.139
        val dLon = (lon2 - lon1) * 111.139 * cosAvgLat
        return sqrt(dLat * dLat + dLon * dLon)
    }
}
