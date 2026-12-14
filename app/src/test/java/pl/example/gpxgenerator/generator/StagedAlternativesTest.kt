package pl.example.gpxgenerator.generator

import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.memory.RouteResourcePolicy
import pl.example.gpxgenerator.memory.RouteResourcesException
import pl.example.gpxgenerator.model.*
import pl.example.gpxgenerator.network.*
import pl.example.gpxgenerator.roadbook.*
import java.io.IOException
import java.io.InterruptedIOException

class StagedAlternativesTest {
    private val start = GeoPoint(50.0, 20.001)
    private val via = GeoPoint(50.0, 20.003)
    private val split = GeoPoint(50.0, 20.006)
    private val end = GeoPoint(50.0, 20.039)
    private val prefs = RoutePreferences()
    private val heap = 512L * 1048576

    private fun graph(branches: Boolean = true): OsmRoadGraph {
        val nodes = mapOf(1L to GeoPoint(50.0, 20.0), 2L to GeoPoint(50.0, 20.005),
            3L to GeoPoint(50.0, 20.007), 4L to GeoPoint(50.0, 20.035), 5L to GeoPoint(50.0, 20.04),
            6L to GeoPoint(50.003, 20.02), 7L to GeoPoint(49.995, 20.02))
        fun way(id: Long, ids: List<Long>) = OsmWay(id, ids, "tertiary", "asphalt", WayDirection.BOTH)
        val roads = mutableListOf(way(1, listOf(1,2,3,4,5)))
        if (branches) roads.addAll(listOf(way(2, listOf(3,6,4)), way(3, listOf(3,7,4))))
        return OsmRoadGraph.build(OverpassResponseData(nodes, roads), prefs)
    }

    private fun leg(from: GeoPoint, target: StageTarget, anchor: RoadAnchor?, book: Boolean): RouteCandidate {
        val graph = graph()
        val trip = if (target.helper) AutomaticStages.routeToHelper(graph, from, target.point, anchor, book) {}
            else ViaRoutePlanner.findPath(graph, from, target.point, startAnchor = anchor, captureTraversals = book)
        val points = trip.path.pathPoints
        return RouteCandidate(points.first(), points.last(), points, prefs, trip.path.totalDistanceKm,
            points.size, endAnchor = trip.endAnchor, roadbook = if (book) RoadbookGenerator.generate(graph, trip.path) else null,
            alternativeRequest = AlternativeRequest(from, RoadBounds.around(from, target.point), null, trip.anchors))
    }

    private fun primary(manual: Boolean, auto: Boolean, book: Boolean = true): RouteCandidate {
        val targets = buildList {
            if (manual) add(StageTarget(via))
            if (auto) add(StageTarget(split, true))
            add(StageTarget(end))
        }
        return StagedRoutePlanner.generatePlan(start, targets, prefs, automatic = auto) { from, target, anchor, _, _ ->
            leg(from, target, anchor, book)
        }
    }

    @Test fun allModesReuseEachGraphOnceAndJudgeDiversityAcrossTheWholeTrack() {
        for ((manual, auto) in listOf(true to false, false to true, true to true)) {
            val a = primary(manual, auto)
            assertTrue(a.canFindAlternatives)
            var loads = 0
            val variants = StagedAlternatives.find(a) { part, _ ->
                loads++
                RouteAlternatives.find(graph(), part, {}, stage = true, withBook = true)
            }
            assertEquals(a.stages.size, loads)
            assertEquals(2, variants.size)
            for (route in listOf(a) + variants) {
                val notes = route.roadbook!!.instructions
                assertEquals(if (manual) listOf(via) else emptyList<GeoPoint>(), route.viaPoints)
                assertEquals(if (manual) listOf(1) else emptyList<Int>(), notes.flatMap { it.viaNumbers })
                assertEquals(1, notes.count { it.maneuver == RoadbookManeuver.START })
                assertEquals(1, notes.count { it.maneuver == RoadbookManeuver.FINISH })
                assertEquals(route.estimatedDistanceKm, notes.last().distanceKm, 1e-8)
                for (note in notes) assertEquals(route.roadPoints[note.pathIndex], note.point)
                assertEquals(auto, route.automaticStages)
                for (stage in route.stages.filter { it.helper }) {
                    val j = stage.endPathIndex
                    assertEquals(graph().nodes[2L], route.roadPoints[j - 1])
                    assertEquals(graph().nodes[3L], route.roadPoints[j + 1])
                    assertTrue(notes.none { it.pathIndex == j })
                }
            }
        }
    }

    @Test fun noRoadbookOrSyntheticAlternativesWhenThereIsOnlyOneRoad() {
        val a = primary(true, true, false)
        val variants = StagedAlternatives.find(a) { part, _ ->
            RouteAlternatives.find(graph(false), part, {}, stage = true)
        }
        assertTrue(variants.isEmpty())
        assertNull(a.roadbook)
        assertTrue(StagedAlternatives.find(a) { part, _ ->
            RouteAlternatives.find(graph(), part, {}, stage = true)
        }.all { it.roadbook == null })
    }

    @Test fun invalidatedDataMissingNotesAndCancellationCannotReturnPartialChoices() {
        val a = primary(true, true)
        val warning = RouteResourcePolicy.assess(1_500_000, 1, heap)
        assertFalse(a.copy(resourceWarning = warning).canFindAlternatives)
        assertFalse(a.copy(stages = a.stages.dropLast(1)).canFindAlternatives)
        for (error in listOf(RouteResourcesException(warning), InterruptedIOException(), IOException("droga"))) {
            var loads = 0
            val thrown = assertThrows(IOException::class.java) {
                StagedAlternatives.find(a) { part, _ ->
                    if (++loads == 2) throw error
                    RouteAlternatives.find(graph(), part, {}, stage = true, withBook = true)
                }
            }
            assertEquals(error.javaClass, thrown.javaClass)
            assertEquals(2, loads)
        }
        assertThrows(IOException::class.java) {
            StagedAlternatives.find(a) { part, _ -> RouteAlternatives.find(graph(), part, {}, stage = true) }
        }
    }

    @Test fun smallerHeapsSplitEarlierAndFiveManualViaStayInOrder() {
        val stops = (1..5).map { GeoPoint(50.0 + it, 20.0) }
        val destination = GeoPoint(56.0, 20.0)
        val normal = AutomaticStages.plan(start, stops, destination, heap)
        val small = AutomaticStages.plan(start, stops, destination, heap / 4)
        assertEquals(stops + destination, small.filterNot { it.helper }.map { it.point })
        assertTrue(small.size > normal.size)
        assertEquals(listOf(StageTarget(end)), AutomaticStages.plan(start, emptyList(), end, heap))
        assertThrows(IllegalArgumentException::class.java) {
            AutomaticStages.plan(start, emptyList(), GeoPoint(-50.0, 20.0), heap)
        }
    }

    @Test fun denseStageIsSubdividedBeforeGraphConstructionWithoutLosingLaterStops() {
        val far = GeoPoint(50.0, 20.6)
        val finish = GeoPoint(50.0, 20.7)
        for (nodes in listOf(1_500_000, 2_000_000)) {
            var calls = 0
            val a = StagedRoutePlanner.generatePlan(start, listOf(StageTarget(far), StageTarget(finish)),
                prefs, automatic = true) { from, target, _, canSplit, _ ->
                if (++calls == 1) {
                    assertTrue(canSplit)
                    throw RouteResourcesException(RouteResourcePolicy.assess(nodes, 1, heap))
                }
                val to = target.point
                val anchor = RoadAnchor(1, 2, .5, to, "tertiary", from, to, target.helper)
                RouteCandidate(from, to, listOf(from, to), prefs, from.distanceTo(to), 2, endAnchor = anchor)
            }
            assertEquals(4, calls)
            assertEquals(listOf(far), a.viaPoints)
            assertEquals(finish, a.end)
            assertEquals(listOf(true, false, false), a.stages.map { it.helper })
        }
    }

    @Test fun onlyAutomaticJoinsForbidReversingOnTheAdjacentNode() {
        val graph = graph(false)
        val join = primary(false, true).stages.first().request!!.anchors.last()
        val manual = join.copy(through = false)
        val opposite = RoadRoutePlanner.findPath(graph, end, join.point, endAnchor = manual)
        assertEquals(join.point, opposite.path.pathPoints.last())
        assertThrows(IOException::class.java) {
            RoadRoutePlanner.findPath(graph, end, join.point, endAnchor = join)
        }
        assertThrows(IOException::class.java) {
            RoadRoutePlanner.findPath(graph, join.point, start, startAnchor = join)
        }
        assertEquals(start, RoadRoutePlanner.findPath(graph, join.point, start, startAnchor = manual).path.pathPoints.last())
    }

    @Test fun automatedStageHasSpaceForDetoursEvenWhenItsEndpointsAreOnTheSameMeridian() {
        val north = start.copy(latitude = 50.5)
        val narrow = RoadBounds.around(start, north)
        val expanded = StageTarget(north, true).boundsFrom(start, false)
        assertTrue(expanded.contains(narrow))
        assertTrue(expanded.minLon < start.longitude - .2)
        assertEquals(narrow, StageTarget(north).boundsFrom(start, false))
        assertEquals(expanded, StageTarget(north).boundsFrom(start, true))
    }

    @Test fun disconnectedNearbySegmentsDoNotExhaustTheSearchBeforeADifferentRoad() {
        val from = GeoPoint(50.0, 19.9)
        val target = GeoPoint(50.0, 20.0)
        val nodes = mutableMapOf(1L to from, 2L to GeoPoint(50.01, 19.995),
            3L to GeoPoint(50.01, 20.005), 4L to GeoPoint(50.01, 20.01))
        val roads = mutableListOf(OsmWay(1, listOf(1,2,3,4), "tertiary", "asphalt", WayDirection.BOTH))
        for (i in 0..3) {
            val id = 10L + i * 4
            val lat = if (i < 2) 50.0008 else 49.9992
            val lon = if (i % 2 == 0) 20.002 else 19.998
            for (j in 0..3) nodes[id + j] = GeoPoint(lat, lon + (j - 1.5) * .0001)
            roads.add(OsmWay(id, (id..id+3).toList(), "tertiary", "asphalt", WayDirection.BOTH))
        }
        val graph = OsmRoadGraph.build(OverpassResponseData(nodes, roads), prefs)
        val route = AutomaticStages.routeToHelper(graph, from, target, null, false) {}
        val join = requireNotNull(route.endAnchor)
        assertEquals(2L, join.fromNodeId)
        assertEquals(3L, join.toNodeId)
    }
}
