package pl.example.gpxgenerator.generator

import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.model.*
import pl.example.gpxgenerator.network.*

class RoadComponentsTest {
    private fun graph(): OsmRoadGraph {
        val nodes = (1L..5L).associateWith { GeoPoint(50.0,20.0 + it * 0.001) }
        return OsmRoadGraph.build(OverpassResponseData(nodes,listOf(
            OsmWay(1,listOf(1L,2L,3L,1L),"tertiary","asphalt",WayDirection.FORWARD),
            OsmWay(2,listOf(1L,4L),"residential","asphalt",WayDirection.FORWARD),
            OsmWay(3,listOf(5L,1L),"residential","asphalt",WayDirection.FORWARD))),RoutePreferences())
    }

    @Test fun `directed cycle is joined but one way dead ends remain separate`() {
        val graph = graph()
        val weak = RoadComponents(graph)
        assertEquals(weak.component(1),weak.component(4))
        val strong = RoadComponents(graph,stronglyConnected = true)
        assertEquals(strong.component(1),strong.component(2))
        assertEquals(strong.component(1),strong.component(3))
        assertNotEquals(strong.component(1),strong.component(4))
        assertNotEquals(strong.component(1),strong.component(5))
        assertEquals(3,strong.size(strong.component(1)))
    }

    @Test fun `snapping filter excludes a one way exit even when its source is allowed`() {
        val graph = graph()
        val strong = RoadComponents(graph,stronglyConnected = true)
        val point = graph.nodes.getValue(4)
        val snapped = RoadRoutePlanner.snapPoint(graph,point,1.0,strong.allowed(strong.component(1)))
        assertNotEquals(point,snapped)
        assertTrue(point.distanceTo(snapped) > 0.05)
    }

    @Test fun `coincident coordinates with different ids are not connected`() {
        val point = GeoPoint(50.0,20.0)
        val graph = OsmRoadGraph.build(OverpassResponseData(mapOf(1L to point,2L to point,
            3L to GeoPoint(50.001,20.0),4L to GeoPoint(49.999,20.0)),listOf(
            OsmWay(1,listOf(1L,3L),"tertiary","asphalt",WayDirection.BOTH),
            OsmWay(2,listOf(2L,4L),"tertiary","asphalt",WayDirection.BOTH))),RoutePreferences())
        val strong = RoadComponents(graph,stronglyConnected = true)
        assertNotEquals(strong.component(1),strong.component(2))
    }
}
