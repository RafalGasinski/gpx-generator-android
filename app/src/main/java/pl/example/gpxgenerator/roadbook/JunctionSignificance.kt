package pl.example.gpxgenerator.roadbook

import pl.example.gpxgenerator.generator.RouteTraversal
import pl.example.gpxgenerator.model.OsmRoadGraph
import kotlin.math.abs

/** Heuristics for selecting roadbook decisions, not traffic priority or right of way.
 * Only geometry and highway classes already available in the graph are used.
 */
internal object JunctionSignificance {
    enum class Importance { OMIT, CONFIRMATION, DECISION }
    const val CONFIRMATION_SPACING_KM = .25

    fun classify(graph: OsmRoadGraph, node: Long?, incoming: RouteTraversal,
                 outgoing: RouteTraversal, turn: Double, armCount: Int): Importance {
        // Never suppress an actual substantial change of direction just because it is close.
        if (abs(turn) >= 35.0) return Importance.DECISION
        val arrival = incoming.from.initialBearingTo(incoming.to)
        val routeRank = maxOf(rank(incoming.sourceEdge.highwayType), rank(outgoing.sourceEdge.highwayType))
        val alternatives = graph.adjacency[node].orEmpty().filter {
            it.toNodeId != incoming.sourceEdge.fromNodeId && it.toNodeId != outgoing.sourceEdge.toNodeId
        }
        for (edge in alternatives) {
            val point = graph.nodes[edge.toNodeId] ?: continue
            if (point == outgoing.from) continue
            val branchRank = rank(edge.highwayType)
            val angle = signed(outgoing.from.initialBearingTo(point) - arrival)
            // A comparable road offers a plausible forward continuation: a real fork,
            // including leaving the obvious continuation for a shallow turn.
            if (branchRank <= routeRank && abs(angle) <= 60.0 && abs(angle) <= abs(turn) + 30.0) {
                return Importance.DECISION
            }
            // Crossing/joining a more substantial road remains useful even when going straight.
            if (branchRank < routeRank && branchRank <= 2) return Importance.DECISION
        }
        // Confirm straight passage through substantial crossroads, with spacing applied by caller.
        // Ordinary T-junctions, side streets and tracks do not need a separate box.
        if (armCount >= 4 && routeRank <= 2 && alternatives.any { rank(it.highwayType) <= routeRank }) {
            return Importance.CONFIRMATION
        }
        return Importance.OMIT
    }

    private fun rank(highway: String) = when (highway.removeSuffix("_link")) {
        "motorway", "trunk", "primary" -> 0
        "secondary" -> 1
        "tertiary" -> 2
        "unclassified" -> 3
        "residential" -> 4
        "living_street" -> 5
        "track" -> 6
        else -> 4 // Unknown classification must not be treated as a negligible track.
    }

    private fun signed(angle: Double) = ((angle + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
}
