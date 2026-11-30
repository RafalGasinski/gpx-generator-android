package pl.example.gpxgenerator.generator

import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.model.*
import pl.example.gpxgenerator.network.*
import java.io.IOException

class LoopRoutePlannerTest {
    private val start = GeoPoint(50.0, 20.0)

    @Test fun `all eight directions put auxiliary points ahead and inside shared bounds`() {
        for (bearing in 0..315 step 45) {
            val plan = LoopRoutePlanner.plan(start, 100.0, bearing.toDouble())
            assertEquals(5, plan.alternatives.size)
            val bounds = plan.bounds
            for (via in plan.alternatives.flatten()) {
                val diff = (start.initialBearingTo(via) - bearing + 540) % 360 - 180
                assertTrue(kotlin.math.abs(diff) < 56)
                assertTrue(via.latitude in bounds.minLat..bounds.maxLat)
                assertTrue(via.longitude in bounds.minLon..bounds.maxLon)
            }
            assertTrue(start.latitude in bounds.minLat..bounds.maxLat)
        }
    }

    @Test fun `invalid length direction and coordinates rejected before fetching`() {
        for (km in listOf(0.0, 9.9, 200.1, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertThrows(IllegalArgumentException::class.java) { LoopRoutePlanner.plan(start, km, 0.0) }
        }
        assertThrows(IllegalArgumentException::class.java) { LoopRoutePlanner.plan(start, 50.0, Double.NaN) }
        assertThrows(IllegalArgumentException::class.java) { LoopRoutePlanner.plan(GeoPoint(91.0, 20.0), 50.0, 0.0) }
    }

    private fun triangle(plan: LoopRoutePlanner.Plan, direction: WayDirection = WayDirection.BOTH): OsmRoadGraph {
        val via = plan.alternatives.first()
        val nodes = mapOf(1L to start, 2L to via[0], 3L to via[1],
            // An excluded road exactly on another target must not be chosen as a routing node.
            90L to plan.alternatives[1][0], 91L to plan.alternatives[1][1])
        return OsmRoadGraph.build(OverpassResponseData(nodes, listOf(
            OsmWay(1, listOf(1L, 2L, 3L, 1L), "tertiary", "asphalt", direction),
            OsmWay(2, listOf(90L, 91L), "motorway", "asphalt", WayDirection.BOTH))), RoutePreferences())
    }

    @Test fun `closed route follows graph with ordered auxiliary stops and ignores excluded nodes`() {
        val plan = LoopRoutePlanner.plan(start, 10.0, 180.0)
        val graph = triangle(plan)
        val original = graph.adjacency.mapValues { it.value.toList() }
        val result = LoopRoutePlanner.findPath(graph, plan)
        assertEquals(listOf(start) + plan.alternatives.first() + start, result.route.path.pathPoints)
        assertEquals(0.0, result.repeatedFraction, 0.0)
        assertEquals(5, result.attempts)
        assertEquals(original, graph.adjacency)
    }

    @Test fun `one way closed road remains a valid loop`() {
        val plan = LoopRoutePlanner.plan(start, 10.0, 90.0)
        val result = LoopRoutePlanner.findPath(triangle(plan, WayDirection.FORWARD), plan)
        assertEquals(result.route.path.pathPoints.first(), result.route.path.pathPoints.last())
        assertEquals(plan.alternatives.first(), result.route.viaPoints)
    }

    @Test fun `out and back tree is rejected instead of returned as loop`() {
        val plan = LoopRoutePlanner.plan(start, 10.0, 180.0)
        val nodes = mapOf(1L to start, 2L to plan.alternatives[0][0], 3L to plan.alternatives[0][1])
        val graph = OsmRoadGraph.build(OverpassResponseData(nodes, listOf(
            OsmWay(1, listOf(2L, 1L, 3L), "tertiary", "asphalt", WayDirection.BOTH))), RoutePreferences())
        assertThrows(IOException::class.java) { LoopRoutePlanner.findPath(graph, plan) }
    }

    @Test fun `missing nearby roads fail with useful loop error`() {
        val plan = LoopRoutePlanner.plan(start, 100.0, 180.0)
        val graph = OsmRoadGraph(emptyMap(), emptyMap())
        val error = assertThrows(IOException::class.java) { LoopRoutePlanner.findPath(graph, plan) }
        assertTrue(error.message!!.contains("Zmień kierunek"))
    }

    @Test fun `repetition counts reverse travel by distance`() {
        val a = GeoPoint(50.0,20.0)
        val b = GeoPoint(50.0,20.01)
        assertEquals(0.5, LoopRoutePlanner.repeatedFraction(listOf(a,b,a)), 1e-10)
        assertEquals(1.0, LoopRoutePlanner.repeatedFraction(listOf(a,a)), 0.0)
    }

    @Test fun `interruption cancels attempts`() {
        val plan = LoopRoutePlanner.plan(start, 10.0, 0.0)
        Thread.currentThread().interrupt()
        try {
            assertThrows(java.io.InterruptedIOException::class.java) {
                LoopRoutePlanner.findPath(OsmRoadGraph(emptyMap(), emptyMap()), plan)
            }
        } finally { Thread.interrupted() }
    }
}
