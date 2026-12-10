package pl.example.gpxgenerator.generator

import pl.example.gpxgenerator.memory.RouteMemoryBudget
import pl.example.gpxgenerator.memory.RouteResourceAssessment
import pl.example.gpxgenerator.memory.RouteResourcesException
import pl.example.gpxgenerator.memory.RoutingMemoryException
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.model.RoutePreferences
import pl.example.gpxgenerator.offline.packs.MissingRoadPackCoverage
import pl.example.gpxgenerator.offline.packs.RoadPackReadStats
import pl.example.gpxgenerator.roadbook.*
import java.io.IOException
import java.io.InterruptedIOException

data class RouteStageReport(val number: Int, val start: GeoPoint, val end: GeoPoint,
    val executionTimeMs: Long, val heapUsage: HeapUsage?, val offlineDiagnostics: RoadPackReadStats?)

/** Only completed tracks and diagnostics survive a leg. Its graph stays inside generateLeg. */
internal object StagedRoutePlanner {
    fun generate(start: GeoPoint, end: GeoPoint, via: List<GeoPoint>, preferences: RoutePreferences,
                 onProgress: (String) -> Unit = {},
                 generateLeg: (GeoPoint, GeoPoint, RoadAnchor?, (String) -> Unit) -> RouteCandidate): RouteCandidate {
        require(via.size in 1..ViaRoutePlanner.MAX_VIA_POINTS) { "Tryb etapowy wymaga od 1 do 5 punktów via." }
        val stops = listOf(start) + via + end
        val started = System.nanoTime()
        return HeapMonitor().use { memory ->
            val points = ArrayList<GeoPoint>()
            val reports = ArrayList<RouteStageReport>()
            val snappedVia = ArrayList<GeoPoint>()
            val viaDistances = ArrayList<Double>()
            val notes = ArrayList<RoadbookInstruction>()
            val warnings = linkedSetOf<String>()
            var resourceWarning: RouteResourceAssessment? = null
            var roadbookSuppressed = false
            var anchor: RoadAnchor? = null
            var distance = 0.0
            var fetchMs = 0L
            var routerMs = 0L
            var graphMs = 0L
            var snapMs = 0L
            var aStarMs = 0L
            var borderMs = 0L
            var roadbookMs = 0L
            var confirmationMs = 0L
            var payload = 0L
            var startSnap = 0.0
            var endSnap = 0.0
            var fromCache = true
            var insideBorders = true
            var offline: RoadPackReadStats? = null
            var allOffline = true
            var traversals: ArrayList<RouteTraversal>? = null
            for (i in 0 until stops.lastIndex) {
                RouteMemoryBudget.check("rozpoczęcie etapu ${i + 1}")
                val stage = "Etap ${i + 1}/${stops.lastIndex}"
                memory.beginStage(stage)
                val from = anchor?.point ?: start
                val leg = try {
                    generateLeg(from, stops[i + 1], anchor) { onProgress("$stage · $it") }
                } catch (e: InterruptedIOException) {
                    throw e
                } catch (e: RoutingMemoryException) {
                    throw e
                } catch (e: RouteResourcesException) {
                    throw RouteResourcesException(e.assessment, stage)
                } catch (e: MissingRoadPackCoverage) {
                    throw MissingRoadPackCoverage("$stage · ${e.message}")
                } catch (e: IOException) {
                    throw IOException("$stage · ${e.message}", e)
                }
                if (leg.roadPoints.isEmpty()) throw IOException("$stage · Brak śladu.")
                if (points.isNotEmpty() && points.last() != leg.roadPoints.first()) {
                    throw IOException("$stage · Brak ciągłości przy Via $i. Przesuń punkt via.")
                }
                val lastLeg = i == stops.lastIndex - 1
                val nextAnchor = leg.endAnchor
                if (!lastLeg && (nextAnchor == null || nextAnchor.point != leg.roadPoints.last())) {
                    throw IOException("$stage · Nie udało się ustalić wspólnej drogi dla Via ${i + 1}.")
                }
                val pathOffset = if (points.isEmpty()) 0 else points.lastIndex
                RouteMemoryBudget.check("łączenie śladów etapów", (points.size.toLong() + leg.roadPoints.size) * 8 + 64)
                for (j in (if (points.isEmpty()) 0 else 1)..leg.roadPoints.lastIndex) points.add(leg.roadPoints[j])
                leg.traversals?.let {
                    if (traversals == null) traversals = ArrayList()
                    traversals!!.addAll(it)
                }
                leg.roadbook?.let { book ->
                    warnings.addAll(book.warnings)
                    if (i > 0 && book.instructions.firstOrNull()?.surfaceNotice == SurfaceNotice.START_UNPAVED && notes.isNotEmpty()) {
                        notes[notes.lastIndex] = notes.last().copy(surfaceNotice = SurfaceNotice.ENTER_UNPAVED)
                    }
                    for (note in book.instructions) {
                        if (i > 0 && note.maneuver == RoadbookManeuver.START) continue
                        val isVia = !lastLeg && note.maneuver == RoadbookManeuver.FINISH
                        val km = distance + note.distanceKm
                        notes.add(note.copy(number = notes.size + 1, pathIndex = pathOffset + note.pathIndex,
                            distanceKm = km, distanceFromPreviousKm = km - (notes.lastOrNull()?.distanceKm ?: 0.0),
                            maneuver = if (isVia) RoadbookManeuver.VIA else note.maneuver,
                            viaNumbers = if (isVia) listOf(i + 1) else emptyList()))
                    }
                }
                resourceWarning = resourceWarning ?: leg.resourceWarning
                roadbookSuppressed = roadbookSuppressed || leg.roadbookSuppressed
                reports.add(RouteStageReport(i + 1, leg.start, leg.end, leg.executionTimeMs, leg.heapUsage, leg.offlineDiagnostics))
                if (i == 0) startSnap = leg.startSnapDistanceKm
                if (!lastLeg) {
                    snappedVia.add(leg.end)
                    viaDistances.add(stops[i + 1].distanceTo(leg.end))
                }
                anchor = nextAnchor
                endSnap = leg.endSnapDistanceKm
                distance += leg.estimatedDistanceKm
                fetchMs += leg.fetchTimeMs
                routerMs += leg.routerTimeMs
                graphMs += leg.graphBuildTimeMs
                snapMs += leg.snapTimeMs
                aStarMs += leg.aStarTimeMs
                borderMs += leg.borderPreparationTimeMs
                roadbookMs += leg.roadbookTimeMs
                confirmationMs += leg.resourceConfirmationTimeMs
                payload += leg.payloadSizeBytes
                fromCache = fromCache && leg.fromCache
                insideBorders = insideBorders && leg.graphAreaInsideBorders
                allOffline = allOffline && leg.offlineDiagnostics != null
                leg.offlineDiagnostics?.let { offline = offline?.plus(it) ?: it }
                memory.sample()
            }
            RouteCandidate(points.first(), points.last(), points, preferences, distance, points.size,
                fromCache = fromCache, executionTimeMs = (System.nanoTime() - started) / 1_000_000 - confirmationMs,
                fetchTimeMs = fetchMs, routerTimeMs = routerMs, payloadSizeBytes = payload,
                heapUsage = memory.finish(), graphBuildTimeMs = graphMs, snapTimeMs = snapMs, aStarTimeMs = aStarMs,
                startSnapDistanceKm = startSnap, endSnapDistanceKm = endSnap,
                offlineDiagnostics = if (allOffline) offline else null, viaPoints = snappedVia,
                viaSnapDistancesKm = viaDistances, traversals = traversals,
                roadbook = if (notes.isEmpty() || roadbookSuppressed) null else Roadbook(notes, distance, warnings.toList()),
                roadbookTimeMs = roadbookMs, borderPreparationTimeMs = borderMs,
                graphAreaInsideBorders = insideBorders, endAnchor = anchor, stages = reports,
                resourceWarning = resourceWarning, roadbookSuppressed = roadbookSuppressed,
                resourceConfirmationTimeMs = confirmationMs)
        }
    }

    private operator fun RoadPackReadStats.plus(other: RoadPackReadStats) = copy(
        files = files + other.files, tiles = tiles + other.tiles, compressedBytes = compressedBytes + other.compressedBytes,
        decodedBytes = decodedBytes + other.decodedBytes, elapsedMs = elapsedMs + other.elapsedMs,
        nodes = nodes + other.nodes, ways = ways + other.ways, sources = (sources + other.sources).distinct(),
        manifestMs = manifestMs + other.manifestMs, tileReadMs = tileReadMs + other.tileReadMs,
        mergeMs = mergeMs + other.mergeMs, skippedDuplicateTiles = skippedDuplicateTiles + other.skippedDuplicateTiles,
        inspectedFiles = inspectedFiles + other.inspectedFiles, mergedNodeChecks = mergedNodeChecks + other.mergedNodeChecks,
        skippedNodeReferences = skippedNodeReferences + other.skippedNodeReferences, reusedWays = reusedWays + other.reusedWays)
}
