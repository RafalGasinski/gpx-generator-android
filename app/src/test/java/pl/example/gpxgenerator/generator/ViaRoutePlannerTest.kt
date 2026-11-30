package pl.example.gpxgenerator.generator

import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.model.*
import pl.example.gpxgenerator.network.*
import java.io.IOException

class ViaRoutePlannerTest {
    private val nodes = (1L..7L).associateWith { GeoPoint(50.0, 20.0 + (it - 1) * 0.01) }
    private fun graph(direction: WayDirection = WayDirection.BOTH) = OsmRoadGraph.build(
        OverpassResponseData(nodes, listOf(OsmWay(1, nodes.keys.toList(), "tertiary", "asphalt", direction))), RoutePreferences())

    @Test fun `no via gives exactly the previous path and snap locations`() {
        val graph = graph()
        val old = RoadRoutePlanner.findPath(graph, nodes.getValue(1), nodes.getValue(7))
        val result = ViaRoutePlanner.findPath(graph, nodes.getValue(1), nodes.getValue(7))
        assertEquals(old.path, result.path)
        assertEquals(old.startSnapDistanceKm, result.startSnapDistanceKm, 0.0)
        assertEquals(old.endSnapDistanceKm, result.endSnapDistanceKm, 0.0)
        assertTrue(result.viaPoints.isEmpty())
    }

    @Test fun `five vias are visited in explicit order including backtracking on the same graph`() {
        val graph = graph()
        val original = graph.adjacency.mapValues { it.value.toList() }
        val viaIds = listOf(5L, 2L, 6L, 3L, 4L)
        val progress = ArrayList<String>()
        val result = ViaRoutePlanner.findPath(graph, nodes.getValue(1), nodes.getValue(7), viaIds.map { nodes.getValue(it) }, onProgress = progress::add)
        val expected = listOf(1L,2L,3L,4L,5L,4L,3L,2L,3L,4L,5L,6L,5L,4L,3L,4L,5L,6L,7L)
        assertEquals(expected.map { nodes.getValue(it) }, result.path.pathPoints)
        assertEquals(viaIds.map { nodes.getValue(it) }, result.viaPoints)
        assertEquals(5, result.viaSnapDistancesKm.size)
        val direct = RoadRoutePlanner.findPath(graph, nodes.getValue(1), nodes.getValue(7))
        assertEquals(direct.path.totalDistanceKm * 3, result.path.totalDistanceKm, 1e-9)
        assertEquals(original, graph.adjacency)
        assertEquals(6, progress.size)
        assertTrue(progress.last().contains("Via 5 → Meta"))
    }

    @Test fun `via inside a road segment joins legs at the identical snapped point`() {
        val graph = graph()
        val via = GeoPoint(50.0001, 20.004)
        val result = ViaRoutePlanner.findPath(graph, GeoPoint(50.0,20.002), GeoPoint(50.0,20.008), listOf(via))
        val snapped = result.viaPoints.single()
        assertEquals(50.0, snapped.latitude, 1e-10)
        assertEquals(20.004, snapped.longitude, 1e-10)
        assertTrue(result.viaSnapDistancesKm.single() > 0)
        assertEquals(3, result.path.pathPoints.size)
        assertEquals(snapped, result.path.pathPoints[1])
    }

    @Test fun `repeated via creates no repeated trackpoints or phantom connectors`() {
        val result = ViaRoutePlanner.findPath(graph(), nodes.getValue(1), nodes.getValue(3),
            listOf(nodes.getValue(2), nodes.getValue(2)))
        assertEquals(listOf(nodes.getValue(1),nodes.getValue(2),nodes.getValue(3)), result.path.pathPoints)
        assertEquals(2, result.viaPoints.size)
    }

    @Test fun `unreachable one way leg identifies the failing via pair and returns no partial route`() {
        val error = assertThrows(IOException::class.java) {
            ViaRoutePlanner.findPath(graph(WayDirection.FORWARD), nodes.getValue(1), nodes.getValue(7),
                listOf(nodes.getValue(5), nodes.getValue(2)))
        }
        assertTrue(error.message!!.startsWith("Via 1 → Via 2:"))
    }

    @Test fun `disconnected via is not joined with a straight line`() {
        val extra = mapOf(9L to GeoPoint(50.005,20.005),10L to GeoPoint(50.006,20.005))
        val graph = OsmRoadGraph.build(OverpassResponseData(nodes + extra, listOf(
            OsmWay(1, nodes.keys.toList(), "tertiary", "asphalt", WayDirection.BOTH),
            OsmWay(2, listOf(9L,10L), "tertiary", "asphalt", WayDirection.BOTH))), RoutePreferences())
        val error = assertThrows(IOException::class.java) {
            ViaRoutePlanner.findPath(graph, nodes.getValue(1), nodes.getValue(7), listOf(extra.getValue(9)))
        }
        assertTrue(error.message!!.startsWith("Start → Via 1:"))
    }

    @Test fun `six vias are rejected before routing`() {
        assertThrows(IllegalArgumentException::class.java) {
            ViaRoutePlanner.findPath(graph(), nodes.getValue(1), nodes.getValue(7), List(6) { nodes.getValue(2) })
        }
    }

    @Test fun `bbox includes via outside start end rectangle`() {
        val bounds = RoadBounds.around(listOf(GeoPoint(50.0,20.0),GeoPoint(48.0,23.0),GeoPoint(51.0,21.0)))
        assertEquals(47.64, bounds.minLat, 1e-10)
        assertEquals(51.36, bounds.maxLat, 1e-10)
        assertEquals(19.64, bounds.minLon, 1e-10)
        assertEquals(23.36, bounds.maxLon, 1e-10)
    }

    @Test fun `adaptive itinerary moves all shared stops off disconnected nearby roads consistently`() {
        val spur = mapOf(9L to GeoPoint(50.001,20.02), 10L to GeoPoint(50.001,20.03))
        val graph = OsmRoadGraph.build(OverpassResponseData(nodes + spur, listOf(
            OsmWay(1, nodes.keys.toList(), "tertiary", "asphalt", WayDirection.BOTH),
            OsmWay(2, listOf(9L,10L), "residential", "asphalt", WayDirection.BOTH))), RoutePreferences())
        val via = GeoPoint(50.001,20.025)
        assertThrows(IOException::class.java) {
            ViaRoutePlanner.findPath(graph,nodes.getValue(1),nodes.getValue(7),listOf(via))
        }
        val result = ViaRoutePlanner.findPath(graph,nodes.getValue(1),nodes.getValue(7),listOf(via),adaptStops = true)
        assertEquals(50.0,result.viaPoints.single().latitude,1e-9)
        assertTrue(result.viaSnapDistancesKm.single() > 0.1)
        assertEquals(1,result.path.pathPoints.count { it == result.viaPoints.single() })
        assertTrue(result.path.pathPoints.all { it.latitude == 50.0 })
    }

    @Test fun `adaptive snapping retains bounded displacement and directed restrictions`() {
        assertThrows(IOException::class.java) {
            ViaRoutePlanner.findPath(graph(),nodes.getValue(1),GeoPoint(50.02,20.06),adaptStops = true)
        }
        assertThrows(IOException::class.java) {
            ViaRoutePlanner.findPath(graph(WayDirection.FORWARD),nodes.getValue(7),nodes.getValue(1),adaptStops = true)
        }
    }
}
