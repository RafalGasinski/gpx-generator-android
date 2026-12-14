package pl.example.gpxgenerator.generator

import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.GeneratorViewModel
import pl.example.gpxgenerator.memory.RouteResourcePolicy
import pl.example.gpxgenerator.model.*
import pl.example.gpxgenerator.network.*
import pl.example.gpxgenerator.roadbook.RoadbookGenerator
import java.io.IOException
import java.io.InterruptedIOException

class RouteAlternativesTest {
    private val start = GeoPoint(50.0, 20.001)
    private val via = GeoPoint(50.0, 20.003)
    private val end = GeoPoint(50.0, 20.039)
    private val nodes = mapOf(1L to GeoPoint(50.0, 20.0), 2L to GeoPoint(50.0, 20.005),
        3L to GeoPoint(50.0, 20.035), 4L to GeoPoint(50.0, 20.04),
        5L to GeoPoint(50.003, 20.02), 6L to GeoPoint(49.995, 20.02),
        7L to GeoPoint(50.012, 20.02), 8L to GeoPoint(50.001, 20.02))

    private fun graph(branches: Int = 2): OsmRoadGraph {
        fun way(id: Long, ids: List<Long>, type: String = "tertiary", surface: String = "asphalt") =
            OsmWay(id, ids, type, surface, WayDirection.FORWARD)
        val roads = listOf(way(1, listOf(1,2,3,4)), way(2, listOf(2,7,3)),
            way(3, listOf(2,8,3), "trunk"), way(4, listOf(2,8,3), surface = "gravel"),
            way(5, listOf(3,8,2))) + listOf(way(6, listOf(2,5,3)), way(7, listOf(2,6,3))).take(branches)
        return OsmRoadGraph.build(OverpassResponseData(nodes, roads), RoutePreferences())
    }

    private fun primary(withBook: Boolean = false): RouteCandidate {
        val graph = graph()
        val trip = ViaRoutePlanner.findPath(graph, start, end, listOf(via), captureTraversals = withBook)
        val points = trip.path.pathPoints
        return RouteCandidate(points.first(), points.last(), points, RoutePreferences(), trip.path.totalDistanceKm,
            points.size, viaPoints = trip.viaPoints,
            roadbook = if (withBook) RoadbookGenerator.generate(graph, trip.path, trip.viaPathIndices) else null,
            alternativeRequest = AlternativeRequest(start, RoadBounds.around(start, end), null, trip.anchors))
    }

    @Test fun twoAlternativesRetainExactPartialEdgesViaAndRoadbooksWithoutChangingPrimaryCosts() {
        val a = primary(true)
        val graph = graph()
        val checked = mutableListOf<List<GeoPoint>>()
        val result = RouteAlternatives.find(graph, a, { checked.add(it) })
        assertEquals(2, result.size)
        assertEquals(result.map { it.roadPoints }, checked)
        for ((i, candidate) in result.withIndex()) {
            assertEquals(listOf(a.start, a.viaPoints.single(), nodes[2L], nodes[5L + i], nodes[3L], a.end), candidate.roadPoints)
            assertEquals(a.viaPoints, candidate.viaPoints)
            assertNull(candidate.traversals)
            val book = requireNotNull(candidate.roadbook)
            assertEquals(candidate.estimatedDistanceKm, book.totalDistanceKm, 0.0)
            for (note in book.instructions) assertEquals(candidate.roadPoints[note.pathIndex], note.point)
        }
        assertEquals(a.roadPoints, ViaRoutePlanner.findPath(graph, start, end, listOf(via)).path.pathPoints)
    }

    @Test fun excludesDuplicatesLongDetoursWrongDirectionAndForbiddenRoads() {
        val a = primary()
        assertTrue(RouteAlternatives.find(graph(0), a, {}).isEmpty())
        val b = RouteAlternatives.find(graph(1), a, {}).single()
        assertTrue(nodes[5L] in b.roadPoints)
        assertNull(b.roadbook)
        assertNull(b.traversals)
    }

    @Test fun overlapUsesDistanceAndIgnoresDirection() {
        val a = GeoPoint(0.0, 0.0)
        val b = GeoPoint(0.0, 0.009)
        val c = GeoPoint(0.0, 0.010)
        val index = TrackSegments(listOf(a,b,c))
        assertEquals(1.0, index.overlap(listOf(c,b,a)), 1e-8)
        assertEquals(0.9, index.overlap(listOf(a,b,GeoPoint(0.001, 0.009))), 1e-8)
    }

    @Test fun loopAlternativesKeepTheStartAndUseDifferentThroughStops() {
        val targets = listOf(0, -15, 15).map { angle ->
            listOf(145.0, 215.0).map { start.destinationPoint(3.2, it + angle) }
        }
        val plan = LoopRoutePlanner.Plan(start, 10.0, 180.0, targets)
        val points = (listOf(start) + targets.flatten()).mapIndexed { i, point -> i.toLong() to point }.toMap()
        val ways = (0L..2L).map { i ->
            OsmWay(i, listOf(0L, i * 2 + 1, i * 2 + 2, 0L), "tertiary", "asphalt", WayDirection.FORWARD)
        }
        val graph = OsmRoadGraph.build(OverpassResponseData(points, ways), RoutePreferences())
        val primary = LoopRoutePlanner.findPath(graph, plan)
        val trip = primary.route
        val a = RouteCandidate(start, start, trip.path.pathPoints, RoutePreferences(), trip.path.totalDistanceKm,
            trip.path.pathPoints.size, viaPoints = trip.viaPoints, loopTargetKm = plan.targetKm,
            alternativeRequest = AlternativeRequest(start, plan.bounds, null, trip.anchors, plan, primary.targetIndex))
        val choices = RouteAlternatives.find(graph, a, {})
        assertEquals(2, choices.size)
        assertEquals(targets.toSet(), (listOf(a) + choices).map { it.viaPoints }.toSet())
        for (choice in choices) {
            assertEquals(listOf(start) + choice.viaPoints + start, choice.roadPoints)
            assertEquals(0.0, requireNotNull(choice.loopRepeatedFraction), 0.0)
            assertTrue(choice.estimatedDistanceKm in 8.0..12.0)
        }
    }

    @Test fun changedRoadGeometryDoesNotSilentlyMovePins() {
        val a = primary()
        val changed = OsmRoadGraph(nodes + (1L to GeoPoint(50.001, 20.0)), graph().adjacency)
        assertThrows(IOException::class.java) { RouteAlternatives.find(changed, a, {}) }
    }

    @Test fun warningsSavedRoutesAndIncompleteStagesCannotStartAnotherSearch() {
        val a = primary()
        assertTrue(a.canFindAlternatives)
        val warning = RouteResourcePolicy.assess(1_500_000, 10, 512L * 1024 * 1024)
        assertFalse(a.copy(resourceWarning = warning).canFindAlternatives)
        assertFalse(a.copy(roadbookSuppressed = true).canFindAlternatives)
        assertFalse(a.copy(savedGpx = SavedGpxOrigin("id", "GPX", 0)).canFindAlternatives)
        assertFalse(a.copy(stages = listOf(RouteStageReport(1, a.start, a.end, 1, null, null))).canFindAlternatives)
    }

    @Test fun interruptionAndValidationFailureAbortRatherThanPublishPartialChoices() {
        val a = primary()
        val graph = graph()
        var checked = 0
        assertThrows(IOException::class.java) {
            RouteAlternatives.find(graph, a, { if (++checked == 2) throw IOException("granica") })
        }
        Thread.currentThread().interrupt()
        try {
            assertThrows(InterruptedIOException::class.java) { RouteAlternatives.find(graph, a, {}) }
        } finally { Thread.interrupted() }
    }

    @Test fun switchingVariantsChangesActiveRoadbookAndConfirmedEditClearsAll() {
        val model = GeneratorViewModel()
        val a = primary(true)
        val choices = RouteAlternatives.find(graph(), a, {})
        model.currentCandidate.value = a
        model.showAlternatives(a, choices)
        assertSame(a, model.currentCandidate.value)
        model.selectVariant(2)
        assertSame(choices.last(), model.currentCandidate.value)
        model.requestLoopMode(true)
        model.cancelRouteChange()
        assertEquals(3, model.variants.value.size)
        assertSame(choices.last().roadbook, model.currentCandidate.value?.roadbook)
        model.selectVariant(0)
        assertSame(a, model.currentCandidate.value)
        model.requestLoopMode(true)
        model.confirmRouteChange()
        assertNull(model.currentCandidate.value)
        assertTrue(model.variants.value.isEmpty())
        model.showAlternatives(a, choices)
        assertTrue(model.variants.value.isEmpty())
    }
}
