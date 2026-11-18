package pl.example.gpxgenerator.generator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.model.OsmRoadGraph
import pl.example.gpxgenerator.model.RoutePreferences
import pl.example.gpxgenerator.network.OsmWay
import pl.example.gpxgenerator.network.WayDirection
import pl.example.gpxgenerator.network.OverpassResponseData

/** Local JVM tests: in-memory OSM data, no Android services or network calls. */
class RoutingCoreTest {
    private val points = mapOf(
        1L to GeoPoint(50.0, 20.0),
        2L to GeoPoint(50.0, 20.01),
        3L to GeoPoint(50.0, 20.02),
        4L to GeoPoint(50.01, 20.01)
    )

    @Test
    fun `two-way road is routable in both directions and preserves intermediate geometry`() {
        val graph = graph(way(10, 1, 2, 3))

        assertEquals(listOf(points[1], points[2], points[3]), path(graph, 1, 3).pathPoints)
        assertEquals(listOf(points[3], points[2], points[1]), path(graph, 3, 1).pathPoints)
        // Independent geodesic reference; a small tolerance allows the flat approximation.
        val expectedKm = points.getValue(1).distanceTo(points.getValue(2)) +
            points.getValue(2).distanceTo(points.getValue(3))
        assertEquals(expectedKm, path(graph, 1, 3).totalDistanceKm, 0.01)
    }

    @Test
    fun `one-way road reaches its terminal node but cannot be traversed backwards`() {
        val graph = graph(way(10, 1, 2, 3, oneway = true))

        assertEquals(listOf(points[1], points[2], points[3]), path(graph, 1, 3).pathPoints)
        assertNull(AStarRouter.findPath(graph, 3, 1))
        assertNull(AStarRouter.findPath(graph, 2, 1))
    }

    @Test
    fun `separate ways connect at their shared OSM node`() {
        val graph = graph(way(10, 1, 2), way(20, 2, 3))

        assertEquals(listOf(points[1], points[2], points[3]), path(graph, 1, 3).pathPoints)
    }

    @Test
    fun `disconnected roads do not produce an artificial connection`() {
        val graph = graph(way(10, 1, 2), way(20, 3, 4))

        assertNull(AStarRouter.findPath(graph, 1, 3))
    }

    @Test
    fun `missing intermediate node does not create a shortcut across missing data`() {
        val graph = graph(way(10, 1, 999, 3))

        assertNull(AStarRouter.findPath(graph, 1, 3))
    }

    @Test
    fun `pedestrian shortcut is excluded from motorcycle graph`() {
        val graph = graph(
            way(10, 1, 2, 3),
            way(20, 1, 3, highway = "footway")
        )

        assertFalse(graph.adjacency.values.flatten().any { it.highwayType == "footway" })
        assertEquals(listOf(points[1], points[2], points[3]), path(graph, 1, 3).pathPoints)
    }

    @Test
    fun `weighted route can prefer a longer local road over a shorter secondary road`() {
        val graph = graph(
            way(10, 1, 3, highway = "secondary"),
            way(20, 1, 4, 3, highway = "tertiary")
        )

        val result = path(graph, 1, 3)
        assertEquals(listOf(points[1], points[4], points[3]), result.pathPoints)
        assertTrue(result.totalDistanceKm > points.getValue(1).distanceTo(points.getValue(3)))
    }

    @Test
    fun `identical start and end produce a single point with zero distance`() {
        val graph = graph(way(10, 1, 2))

        val result = path(graph, 1, 1)
        assertEquals(listOf(points[1]), result.pathPoints)
        assertEquals(0.0, result.totalDistanceKm, 0.0)
    }

    @Test
    fun `unknown endpoint returns no path`() {
        val graph = graph(way(10, 1, 2))

        assertNull(AStarRouter.findPath(graph, 999, 2))
        assertNull(AStarRouter.findPath(graph, 1, 999))
    }

    private fun graph(vararg ways: OsmWay): OsmRoadGraph = OsmRoadGraph.build(
        OverpassResponseData(nodes = points, ways = ways.toList()),
        RoutePreferences()
    )

    private fun way(
        id: Long,
        vararg nodes: Long,
        highway: String = "tertiary",
        oneway: Boolean = false
    ) = OsmWay(id, nodes.toList(), highway, "asphalt", if (oneway) WayDirection.FORWARD else WayDirection.BOTH)

    private fun path(graph: OsmRoadGraph, start: Long, end: Long): AStarResult =
        requireNotNull(AStarRouter.findPath(graph, start, end)) {
            "Expected a road path from $start to $end"
        }
}
