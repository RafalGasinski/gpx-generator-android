package pl.example.gpxgenerator.generator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.model.OsmRoadGraph
import pl.example.gpxgenerator.model.RoutePreferences
import pl.example.gpxgenerator.network.OsmWay
import pl.example.gpxgenerator.network.WayDirection
import pl.example.gpxgenerator.network.OverpassResponseData
import java.io.IOException

class RoadRoutePlannerTest {
    private val a = GeoPoint(50.0, 20.0)
    private val b = GeoPoint(50.0, 20.02)

    @Test
    fun `off-road pins are projected onto road segments without adding off-road connectors`() {
        val start = GeoPoint(50.0005, 20.004)
        val end = GeoPoint(49.9995, 20.016)
        val result = RoadRoutePlanner.findPath(graph(), start, end)

        assertEquals(2, result.path.pathPoints.size)
        assertPoint(GeoPoint(50.0, 20.004), result.path.pathPoints.first())
        assertPoint(GeoPoint(50.0, 20.016), result.path.pathPoints.last())
        assertFalse(result.path.pathPoints.contains(start))
        assertFalse(result.path.pathPoints.contains(end))
        assertEquals(0.0556, result.startSnapDistanceKm, 0.001)
        assertEquals(0.0556, result.endSnapDistanceKm, 0.001)
        assertEquals(0.858, result.path.totalDistanceKm, 0.01)
    }

    @Test
    fun `pin farther than 200 metres from road is rejected`() {
        assertThrows(IOException::class.java) {
            RoadRoutePlanner.findPath(graph(), GeoPoint(50.003, 20.004), b)
        }
        assertThrows(IOException::class.java) {
            RoadRoutePlanner.findPath(graph(), a, GeoPoint(50.003, 20.016))
        }
    }

    @Test
    fun `terminal node on one-way road is a valid destination`() {
        val start = GeoPoint(50.0, 20.004)
        val result = RoadRoutePlanner.findPath(graph(oneway = true), start, b)

        assertEquals(2, result.path.pathPoints.size)
        assertPoint(start, result.path.pathPoints.first())
        assertPoint(b, result.path.pathPoints.last())
        assertEquals(start.distanceTo(b), result.path.totalDistanceKm, 0.01)
    }

    @Test
    fun `two interior points on one-way segment cannot route backwards`() {
        assertThrows(IOException::class.java) {
            RoadRoutePlanner.findPath(
                graph(oneway = true), GeoPoint(50.0, 20.016), GeoPoint(50.0, 20.004)
            )
        }
    }

    @Test
    fun `two interior points on two-way segment can route backwards`() {
        val start = GeoPoint(50.0, 20.016)
        val end = GeoPoint(50.0, 20.004)
        val result = RoadRoutePlanner.findPath(graph(), start, end)

        assertEquals(2, result.path.pathPoints.size)
        assertPoint(start, result.path.pathPoints.first())
        assertPoint(end, result.path.pathPoints.last())
        assertEquals(start.distanceTo(end), result.path.totalDistanceKm, 0.01)
    }

    @Test
    fun `route between segments follows intermediate road geometry`() {
        val c = GeoPoint(50.01, 20.02)
        val graph = OsmRoadGraph.build(
            OverpassResponseData(
                mapOf(1L to a, 2L to b, 3L to c),
                listOf(OsmWay(10, listOf(1, 2, 3), "tertiary", "asphalt", WayDirection.BOTH))
            ), RoutePreferences()
        )
        val start = GeoPoint(50.0, 20.004)
        val end = GeoPoint(50.008, 20.02)
        val result = RoadRoutePlanner.findPath(graph, start, end)

        assertEquals(3, result.path.pathPoints.size)
        assertPoint(start, result.path.pathPoints[0])
        assertPoint(b, result.path.pathPoints[1])
        assertPoint(end, result.path.pathPoints[2])
        assertEquals(start.distanceTo(b) + b.distanceTo(end), result.path.totalDistanceKm, 0.01)
    }

    @Test
    fun `disconnected nearest roads do not silently switch to a different road`() {
        val c = GeoPoint(50.001, 20.0)
        val d = GeoPoint(50.001, 20.02)
        val graph = OsmRoadGraph.build(
            OverpassResponseData(
                mapOf(1L to a, 2L to b, 3L to c, 4L to d),
                listOf(
                    OsmWay(10, listOf(1, 2), "tertiary", "asphalt", WayDirection.BOTH),
                    OsmWay(20, listOf(3, 4), "tertiary", "asphalt", WayDirection.BOTH)
                )
            ), RoutePreferences()
        )

        assertThrows(IOException::class.java) {
            RoadRoutePlanner.findPath(graph, GeoPoint(50.0, 20.004), GeoPoint(50.001, 20.016))
        }
    }

    @Test
    fun `coincident projections produce one point with no duplicate connectors`() {
        val pin = GeoPoint(50.0005, 20.01)
        val result = RoadRoutePlanner.findPath(graph(), pin, pin)

        assertEquals(1, result.path.pathPoints.size)
        assertPoint(GeoPoint(50.0, 20.01), result.path.pathPoints.single())
        assertEquals(0.0, result.path.totalDistanceKm, 0.0)
    }

    @Test
    fun `exact road endpoints do not add duplicate points`() {
        val result = RoadRoutePlanner.findPath(graph(oneway = true), a, b)

        assertEquals(listOf(a, b), result.path.pathPoints)
        assertEquals(0.0, result.startSnapDistanceKm, 0.0)
        assertEquals(0.0, result.endSnapDistanceKm, 0.0)
    }

    @Test
    fun `backwards travel on one-way segment uses a real loop when available`() {
        val c = GeoPoint(50.01, 20.01)
        val graph = OsmRoadGraph.build(
            OverpassResponseData(
                mapOf(1L to a, 2L to b, 3L to c),
                listOf(OsmWay(10, listOf(1, 2, 3, 1), "tertiary", "asphalt", WayDirection.FORWARD))
            ), RoutePreferences()
        )
        val start = GeoPoint(50.0, 20.016)
        val end = GeoPoint(50.0, 20.004)
        val result = RoadRoutePlanner.findPath(graph, start, end)

        assertEquals(5, result.path.pathPoints.size)
        assertPoint(start, result.path.pathPoints[0])
        assertEquals(listOf(b, c, a), result.path.pathPoints.subList(1, 4))
        assertPoint(end, result.path.pathPoints[4])
    }

    @Test
    fun `empty graph reports missing road`() {
        assertThrows(IOException::class.java) {
            RoadRoutePlanner.findPath(OsmRoadGraph(emptyMap(), emptyMap()), a, b)
        }
    }

    @Test
    fun `excluded road cannot be used for snapping`() {
        val graph = OsmRoadGraph.build(
            OverpassResponseData(
                mapOf(1L to a, 2L to b),
                listOf(OsmWay(10, listOf(1, 2), "footway", "asphalt", WayDirection.BOTH))
            ), RoutePreferences()
        )

        assertThrows(IOException::class.java) { RoadRoutePlanner.findPath(graph, a, b) }
    }

    @Test
    fun `consecutive routes do not modify the shared graph`() {
        val graph = graph()
        val originalNodes = graph.nodes.toMap()
        val originalEdges = graph.adjacency.mapValues { it.value.toList() }
        val start = GeoPoint(50.0, 20.004)
        val end = GeoPoint(50.0, 20.016)

        RoadRoutePlanner.findPath(graph, start, end)
        val reverse = RoadRoutePlanner.findPath(graph, end, start)

        assertEquals(originalNodes, graph.nodes)
        assertEquals(originalEdges, graph.adjacency)
        assertPoint(end, reverse.path.pathPoints.first())
        assertPoint(start, reverse.path.pathPoints.last())
    }

    private fun graph(oneway: Boolean = false) = OsmRoadGraph.build(
        OverpassResponseData(
            mapOf(1L to a, 2L to b),
            listOf(OsmWay(10, listOf(1, 2), "tertiary", "asphalt", if (oneway) WayDirection.FORWARD else WayDirection.BOTH))
        ), RoutePreferences()
    )

    private fun assertPoint(expected: GeoPoint, actual: GeoPoint) {
        assertEquals(expected.latitude, actual.latitude, 1e-9)
        assertEquals(expected.longitude, actual.longitude, 1e-9)
    }
}
