package pl.example.gpxgenerator.roadbook

import pl.example.gpxgenerator.generator.AStarResult
import pl.example.gpxgenerator.generator.locatedTraversals
import pl.example.gpxgenerator.memory.RouteMemoryBudget
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.model.OsmRoadGraph
import kotlin.math.abs

/** Offline, read-only analysis while the routing graph is still available.
 * Index incoming arms only at nodes visited by this route, not across the whole graph.
 */
object RoadbookGenerator {
    fun generate(graph: OsmRoadGraph, path: AStarResult, viaPathIndices: List<Int> = emptyList()): Roadbook {
        requireNotNull(path.traversals) { "Roadbook wymaga zapisu krawędzi podczas routingu." }
        require(path.pathPoints.isNotEmpty())
        require(viaPathIndices.all { it in path.pathPoints.indices })
        RouteMemoryBudget.check("przygotowanie roadbooka")
        val steps = path.locatedTraversals().filter { it.traversal.from != it.traversal.to }.toList()
        val visits = HashMap<Long, MutableSet<Long>>()
        for ((index, step) in steps.withIndex()) {
            if (index and 1023 == 0) RouteMemoryBudget.check("indeks roadbooka", (visits.size + 1024L) * 256)
            val edge = step.traversal.edge
            if (edge.fromNodeId in graph.nodes) visits.putIfAbsent(edge.fromNodeId, HashSet())
            if (edge.toNodeId in graph.nodes) visits.putIfAbsent(edge.toNodeId, HashSet())
        }
        var checked = 0
        // Include inbound-only roads: they are visible arms even when one cannot exit into them.
        for ((from, edges) in graph.adjacency) {
            if (checked++ and 1023 == 0) RouteMemoryBudget.check("odnogi roadbooka")
            for (edge in edges) {
                visits[from]?.add(edge.toNodeId)
                visits[edge.toNodeId]?.add(from)
            }
        }
        val viaByIndex = viaPathIndices.withIndex().groupBy({ it.value }, { it.index + 1 })
        val notes = ArrayList<RoadbookInstruction>()
        fun add(index: Int, km: Double, maneuver: RoadbookManeuver, turn: Double?, arms: List<JunctionArm>,
                vias: List<Int> = viaByIndex[index].orEmpty(), roundabout: RoundaboutPassage? = null,
                surfaceNotice: SurfaceNotice? = null) {
            RouteMemoryBudget.check("instrukcje roadbooka", (notes.size + 1L) * 256)
            notes.add(RoadbookInstruction(notes.size + 1, index, path.pathPoints[index], km,
                km - (notes.lastOrNull()?.distanceKm ?: 0.0), maneuver, turn, arms, vias, roundabout, surfaceNotice))
        }
        add(0, 0.0, RoadbookManeuver.START, null, emptyList(), surfaceNotice =
            if (steps.firstOrNull()?.traversal?.sourceEdge in graph.unpavedEdges) SurfaceNotice.START_UNPAVED else null)
        var nextOrdinary = 1
        for (i in steps.indices) {
            if (i < nextOrdinary && i != 0) continue
            if (steps[i].traversal.sourceEdge in graph.roundaboutEdges) {
                var last = i
                while (last < steps.lastIndex && steps[last + 1].traversal.sourceEdge in graph.roundaboutEdges) last++
                val before = steps.getOrNull(i - 1)?.traversal
                val after = steps.getOrNull(last + 1)?.traversal
                val start = steps[i]
                val finish = steps[last]
                var exits = 0
                // Start at the first node reached AFTER entry. The entry road counts only if
                // reached again after going around the circle (a full-turn exit).
                for (j in i..last) {
                    val id = steps[j].traversal.edge.toNodeId
                    if (graph.adjacency[id].orEmpty().any { it !in graph.roundaboutEdges }) exits++
                }
                val orientation = before?.from?.initialBearingTo(start.traversal.from)
                    ?: start.traversal.from.initialBearingTo(start.traversal.to)
                val entry = before?.let { normalize(start.traversal.from.initialBearingTo(it.from) - orientation) }
                val exit = after?.let { normalize(finish.traversal.to.initialBearingTo(it.to) - orientation) }
                val arms = buildList {
                    if (entry != null) add(JunctionArm(entry, true, false))
                    if (exit != null) add(JunctionArm(exit, false, true))
                }
                val onUnpaved = start.traversal.sourceEdge in graph.unpavedEdges
                val entersUnpaved = onUnpaved && before != null && before.sourceEdge !in graph.unpavedEdges
                val exitUnpaved = after != null && after.sourceEdge in graph.unpavedEdges && finish.traversal.sourceEdge !in graph.unpavedEdges
                val surfaceNotice = when {
                    entersUnpaved -> SurfaceNotice.ENTER_UNPAVED
                    exitUnpaved -> SurfaceNotice.ROUNDABOUT_EXIT_UNPAVED
                    (i + 1..last).any { steps[it].traversal.sourceEdge in graph.unpavedEdges &&
                        steps[it - 1].traversal.sourceEdge !in graph.unpavedEdges } -> SurfaceNotice.ROUNDABOUT_UNPAVED
                    else -> null
                }
                val endIndex = after?.let { steps[last + 1].fromPathIndex } ?: finish.toPathIndex
                val vias = viaByIndex.filterKeys { it in start.fromPathIndex..endIndex }.values.flatten()
                add(start.fromPathIndex, start.startDistanceKm, RoadbookManeuver.ROUNDABOUT, null, arms,
                    vias, RoundaboutPassage(if (before != null && after != null && exits > 0) exits else null,
                        startsInside = before == null, endsInside = after == null), surfaceNotice)
                nextOrdinary = last + 2 // The departure is already part of this instruction.
                continue
            }
            if (i == 0) continue
            if (i and 255 == 0) RouteMemoryBudget.check("analiza skrzyżowań roadbooka")
            val before = steps[i - 1]
            val after = steps[i]
            val incoming = before.traversal
            val outgoing = after.traversal
            val index = after.fromPathIndex
            val entersUnpaved = outgoing.sourceEdge in graph.unpavedEdges && incoming.sourceEdge !in graph.unpavedEdges
            // Ignore zero-length transitions; repeated user vias are annotations at the same index.
            if (incoming.from == incoming.to || outgoing.from == outgoing.to) continue
            val bearing = incoming.from.initialBearingTo(incoming.to)
            val turn = signed(outgoing.from.initialBearingTo(outgoing.to) - bearing)
            val sourceA = incoming.sourceEdge
            val sourceB = outgoing.sourceEdge
            val reversal = sourceA.fromNodeId == sourceB.toNodeId && sourceA.toNodeId == sourceB.fromNodeId
            val node = outgoing.edge.fromNodeId.takeIf { graph.nodes[it] == outgoing.from }
            val neighbors = visits[node].orEmpty().mapNotNull { graph.nodes[it] }.distinct()
                .filter { it != outgoing.from }
            if (neighbors.size < 3 && !reversal && !entersUnpaved && index !in viaByIndex) continue
            if (!reversal && !entersUnpaved && index !in viaByIndex) {
                when (JunctionSignificance.classify(graph, node, incoming, outgoing, turn, neighbors.size)) {
                    JunctionSignificance.Importance.OMIT -> continue
                    JunctionSignificance.Importance.CONFIRMATION -> if (notes.size > 1 &&
                        after.startDistanceKm - notes.last().distanceKm < JunctionSignificance.CONFIRMATION_SPACING_KM) continue
                    JunctionSignificance.Importance.DECISION -> Unit
                }
            }
            val entry = outgoing.from.initialBearingTo(incoming.from)
            val exit = outgoing.from.initialBearingTo(outgoing.to)
            val bearings = mutableListOf(entry)
            fun include(value: Double) {
                // Geometrically coincident arms need just one line, even with parallel graph edges.
                if (bearings.none { abs(signed(it - value)) < 1.0 }) bearings.add(value)
            }
            include(exit)
            for (neighbor in neighbors) include(outgoing.from.initialBearingTo(neighbor))
            val arms = bearings.map { arm -> JunctionArm(normalize(arm - bearing),
                abs(signed(arm - entry)) < 1.0, abs(signed(arm - exit)) < 1.0) }
                .sortedBy { it.relativeBearing }
            val maneuver = when {
                reversal -> RoadbookManeuver.U_TURN
                neighbors.size < 3 && index in viaByIndex -> RoadbookManeuver.VIA
                abs(turn) <= 20.0 -> RoadbookManeuver.STRAIGHT
                turn < 0 -> RoadbookManeuver.LEFT
                else -> RoadbookManeuver.RIGHT
            }
            add(index, after.startDistanceKm, maneuver, turn, arms,
                surfaceNotice = if (entersUnpaved) SurfaceNotice.ENTER_UNPAVED else null)
        }
        // Preserve the router's original total rather than changing floating point summation order.
        add(path.pathPoints.lastIndex, path.totalDistanceKm, RoadbookManeuver.FINISH, null, emptyList())
        val book = Roadbook(notes, path.totalDistanceKm)
        return if (graph.hasRoundaboutMetadata) book else book.copy(warnings = book.warnings +
            "Ta paczka v1 nie zawiera oznaczeń rond. Zaktualizuj paczkę do v2, aby rozpoznawać ronda.")
    }

    private fun normalize(angle: Double) = (angle % 360.0 + 360.0) % 360.0
    private fun signed(angle: Double) = normalize(angle + 180.0) - 180.0
}
