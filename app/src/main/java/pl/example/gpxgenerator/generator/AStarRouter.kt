package pl.example.gpxgenerator.generator

import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.model.OsmRoadGraph
import pl.example.gpxgenerator.model.OsmGraphEdge
import java.util.PriorityQueue
import kotlin.math.cos
import kotlin.math.sqrt

data class AStarResult(
    val pathPoints: List<GeoPoint>,
    val totalDistanceKm: Double
)

private data class NodeScore(val nodeId: Long, val fScore: Double) : Comparable<NodeScore> {
    override fun compareTo(other: NodeScore): Int = fScore.compareTo(other.fScore)
}

object AStarRouter {

    fun findPath(
        graph: OsmRoadGraph,
        startNodeId: Long,
        endNodeId: Long,
        extraNodes: Map<Long, GeoPoint> = emptyMap(),
        extraEdges: Map<Long, List<OsmGraphEdge>> = emptyMap()
    ): AStarResult? {
        val targetPoint = extraNodes[endNodeId] ?: graph.nodes[endNodeId] ?: return null
        val startPoint = extraNodes[startNodeId] ?: graph.nodes[startNodeId] ?: return null

        val avgLatRad = Math.toRadians((startPoint.latitude + targetPoint.latitude) / 2.0)
        val cosAvgLat = cos(avgLatRad)

        val targetLat = targetPoint.latitude
        val targetLon = targetPoint.longitude

        val gScore = HashMap<Long, Double>(graph.nodes.size / 2)
        val cameFrom = HashMap<Long, OsmGraphEdge>(graph.nodes.size / 2)
        val closedSet = HashSet<Long>(graph.nodes.size / 2)

        val openSet = PriorityQueue<NodeScore>()

        gScore[startNodeId] = 0.0
        val initialH = fastFlatDistanceKm(startPoint.latitude, startPoint.longitude, targetLat, targetLon, cosAvgLat)
        openSet.add(NodeScore(startNodeId, initialH))

        while (openSet.isNotEmpty()) {
            val current = openSet.poll() ?: break
            val currNodeId = current.nodeId

            if (currNodeId == endNodeId) {
                return reconstructPath(graph, cameFrom, endNodeId, extraNodes)
            }

            if (!closedSet.add(currNodeId)) {
                continue
            }

            val currentG = gScore[currNodeId] ?: continue

            val baseEdges = graph.adjacency[currNodeId].orEmpty()
            val edges = extraEdges[currNodeId]?.let { baseEdges + it } ?: baseEdges
            for (edge in edges) {
                val neighborId = edge.toNodeId
                if (neighborId in closedSet) continue

                val tentativeG = currentG + edge.weightedCost

                if (tentativeG < (gScore[neighborId] ?: Double.MAX_VALUE)) {
                    cameFrom[neighborId] = edge
                    gScore[neighborId] = tentativeG

                    val neighborPoint = extraNodes[neighborId] ?: graph.nodes[neighborId]
                    if (neighborPoint != null) {
                        val h = fastFlatDistanceKm(neighborPoint.latitude, neighborPoint.longitude, targetLat, targetLon, cosAvgLat)
                        openSet.add(NodeScore(neighborId, tentativeG + h))
                    }
                }
            }
        }

        return null
    }

    private fun reconstructPath(
        graph: OsmRoadGraph,
        cameFrom: Map<Long, OsmGraphEdge>,
        endNodeId: Long,
        extraNodes: Map<Long, GeoPoint>
    ): AStarResult {
        val pathNodeIds = mutableListOf<Long>()
        var curr: Long? = endNodeId
        var totalDistKm = 0.0

        while (curr != null) {
            pathNodeIds.add(curr)
            val edge = cameFrom[curr]
            totalDistKm += edge?.distanceKm ?: 0.0
            curr = edge?.fromNodeId
        }

        pathNodeIds.reverse()

        val points = pathNodeIds.mapNotNull { extraNodes[it] ?: graph.nodes[it] }

        return AStarResult(points, totalDistKm)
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
