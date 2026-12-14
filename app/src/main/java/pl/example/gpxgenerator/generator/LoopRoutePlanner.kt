package pl.example.gpxgenerator.generator

import pl.example.gpxgenerator.memory.RouteMemoryBudget
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.model.OsmRoadGraph
import pl.example.gpxgenerator.network.RoadBounds
import pl.example.gpxgenerator.memory.RoutingMemoryException
import java.io.IOException
import java.io.InterruptedIOException
import kotlin.math.abs
import kotlin.math.cos

/** Bounded first version: five triangles, one data envelope and one shared road graph. */
object LoopRoutePlanner {
    data class Plan(val start: GeoPoint, val targetKm: Double, val bearing: Double,
                    val alternatives: List<List<GeoPoint>>) {
        val bounds: RoadBounds get() = RoadBounds.around(listOf(start) + alternatives.flatten())
    }
    data class Result(val route: ItineraryResult, val repeatedFraction: Double, val attempts: Int, val targetIndex: Int = attempts - 1)

    fun plan(start: GeoPoint, targetKm: Double, bearing: Double): Plan {
        require(targetKm.isFinite() && targetKm in 10.0..200.0) { "Długość pętli musi wynosić od 10 do 200 km." }
        require(bearing.isFinite()) { "Nieprawidłowy kierunek pętli." }
        require(start.latitude.isFinite() && start.latitude in -85.0..85.0 &&
            start.longitude.isFinite() && start.longitude in -180.0..180.0) { "Nieprawidłowy punkt startowy." }
        val direction = (bearing % 360 + 360) % 360
        // The geometric perimeter is shorter than the requested road distance.
        val alternatives = listOf(1.0 to 0.0, 0.8 to -20.0, 1.2 to 0.0, 0.8 to 20.0, 0.6 to 0.0).map { (scale, rotation) ->
            val radius = targetKm / 4.1 * scale
            listOf(start.destinationPoint(radius, direction + rotation - 35), start.destinationPoint(radius, direction + rotation + 35))
        }
        return Plan(start, targetKm, direction, alternatives)
    }

    fun findPath(graph: OsmRoadGraph, plan: Plan, captureTraversals: Boolean = false, onProgress: (String) -> Unit = {}): Result =
        requireNotNull(search(graph, plan, captureTraversals, onProgress))

    /** Reuse component analysis and the through-stop checks across all remaining target pairs. */
    internal fun visitAlternatives(graph: OsmRoadGraph, plan: Plan, originalIndex: Int, captureTraversals: Boolean,
                                   onProgress: (String) -> Unit, acceptAndStop: (Result) -> Boolean) {
        // Rotate the successful triangle first. Keep both new targets inside the original data envelope.
        val bounds = plan.bounds
        val chosen = plan.alternatives[originalIndex]
        val rotated = listOf(-15.0, 15.0).map { angle ->
            chosen.map { point ->
                plan.start.destinationPoint(plan.start.distanceTo(point), plan.start.initialBearingTo(point) + angle)
            }
        }.filter { pair -> pair.all {
            it.latitude in bounds.minLat..bounds.maxLat && it.longitude in bounds.minLon..bounds.maxLon
        } }
        val remaining = plan.alternatives.filterIndexed { index, _ -> index != originalIndex }
        search(graph, plan.copy(alternatives = rotated + remaining), captureTraversals, onProgress, acceptAndStop)
    }

    private fun search(graph: OsmRoadGraph, plan: Plan, captureTraversals: Boolean, onProgress: (String) -> Unit,
                       acceptAndStop: ((Result) -> Boolean)? = null): Result? {
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Przerwano wyznaczanie pętli")
        val preparationStarted = System.nanoTime()
        val components = RoadComponents(graph, stronglyConnected = true)
        val component = components.nearby(plan.start, 1.0).keys.maxByOrNull { components.size(it) }
            ?: throw IOException("Brak połączonych dróg do pętli w promieniu 1 km od startu. Zmień kierunek lub punkt startowy.")
        val allowed = components.allowed(component)
        val actualStart = RoadRoutePlanner.snapPoint(graph, plan.start, 1.0, allowed)
        var rejectedConnection = 0
        var rejectedRepetition = 0
        var rejectedDistance = 0
        var rejectedTargets = 0
        var rejectedTurns = 0
        var best: Result? = null
        var bestScore = Double.POSITIVE_INFINITY
        var lastFailure: IOException? = null
        var snapMs = (System.nanoTime() - preparationStarted) / 1_000_000
        var aStarMs = 0L
        var attempts = 0
        for ((index, targets) in plan.alternatives.withIndex()) {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Przerwano wyznaczanie pętli")
            attempts = index + 1
            onProgress("Pętla: próba ${index + 1}/${plan.alternatives.size}")
            // Generated targets are not user pins: place them on nearby routable graph nodes first.
            val selectionStarted = System.nanoTime()
            val via = targets.map { target -> nearestRoutableNode(graph, target, allowed) }
            snapMs += (System.nanoTime() - selectionStarted) / 1_000_000
            if (via.any { it == null } || via.filterNotNull().zip(targets).any { (point, target) ->
                    point.distanceTo(target) > minOf(5.0, plan.targetKm / 10) }) { rejectedTargets++; continue }
            val initial = try { ViaRoutePlanner.findConstrained(graph, actualStart, via.filterNotNull(), allowed, captureTraversals) {
                onProgress("Pętla ${index + 1}/${plan.alternatives.size}: $it")
            } } catch (e: InterruptedIOException) { throw e }
              catch (e: RoutingMemoryException) { throw e }
              catch (e: IOException) { rejectedConnection++; lastFailure = e; continue }
            snapMs += initial.snapTimeMs
            aStarMs += initial.aStarTimeMs
            val through = LoopThroughStops.relocate(initial)
            if (through == null) { rejectedTurns++; continue }
            val route = if (through == initial.viaPoints) initial else {
                onProgress("Pętla ${index + 1}: przesuwanie punktów pomocniczych na przelotowe drogi...")
                val corrected = try { ViaRoutePlanner.findConstrained(graph, actualStart, through, allowed, captureTraversals) {
                    onProgress("Pętla ${index + 1}, korekta punktów: $it")
                } } catch (e: InterruptedIOException) { throw e }
                  catch (e: RoutingMemoryException) { throw e }
                  catch (e: IOException) { rejectedConnection++; lastFailure = e; continue }
                snapMs += corrected.snapTimeMs
                aStarMs += corrected.aStarTimeMs
                // One bounded correction. A candidate still requiring reversal is rejected.
                if (LoopThroughStops.relocate(corrected) != corrected.viaPoints) { rejectedTurns++; continue }
                corrected
            }
            if (route.path.totalDistanceKm < 1.0) continue
            val repeated = repeatedFraction(route.path.pathPoints)
            // Reject routes that mostly go out and return over the same roads.
            if (repeated > 0.45) { rejectedRepetition++; continue }
            val error = abs(route.path.totalDistanceKm - plan.targetKm) / plan.targetKm
            if (error > 0.6) { rejectedDistance++; continue }
            if (acceptAndStop != null) {
                if (error <= 0.20 && acceptAndStop(Result(route, repeated, attempts))) break
                continue
            }
            val score = error + repeated
            if (score < bestScore) {
                bestScore = score
                best = Result(route, repeated, index + 1)
            }
            if (error <= 0.15 && repeated <= 0.1) break
        }
        if (acceptAndStop != null) return null
        val result = best ?: throw IOException("Nie udało się znaleźć sensownej pętli. Zmień kierunek, długość lub punkt startowy. " +
            "Próby: brak połączenia $rejectedConnection, powroty tą samą drogą $rejectedRepetition, " +
            "niedopasowany dystans $rejectedDistance, brak pobliskiej drogi $rejectedTargets, zawracanie przy via $rejectedTurns.", lastFailure)
        return result.copy(attempts = attempts, route = result.route.copy(snapTimeMs = snapMs, aStarTimeMs = aStarMs,
            startSnapDistanceKm = plan.start.distanceTo(actualStart), endSnapDistanceKm = plan.start.distanceTo(actualStart)))
    }

    private fun nearestRoutableNode(graph: OsmRoadGraph, target: GeoPoint, allowed: (Long) -> Boolean): GeoPoint? {
        var best: GeoPoint? = null
        var minimum = Double.POSITIVE_INFINITY
        val longitudeScale = cos(Math.toRadians(target.latitude))
        for ((id, edges) in graph.adjacency) {
            if (edges.isEmpty() || !allowed(id)) continue
            val point = graph.nodes[id] ?: continue
            val dy = point.latitude - target.latitude
            val dx = (point.longitude - target.longitude) * longitudeScale
            val distance = dx * dx + dy * dy
            if (distance < minimum) { minimum = distance; best = point }
        }
        return best
    }

    /** Approximate repeated distance; treats both directions of an identical segment as one road. */
    internal fun repeatedFraction(points: List<GeoPoint>): Double {
        RouteMemoryBudget.check("ocena powtórzeń pętli", points.size * 128L)
        val seen = HashSet<Set<GeoPoint>>()
        var total = 0.0
        var repeated = 0.0
        for (i in 1 until points.size) {
            val distance = points[i - 1].distanceTo(points[i])
            total += distance
            if (!seen.add(setOf(points[i - 1], points[i]))) repeated += distance
        }
        return if (total == 0.0) 1.0 else repeated / total
    }
}
