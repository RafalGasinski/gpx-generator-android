package pl.example.gpxgenerator.model

import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.network.*

class CompactAdjacencyTest {
    private fun data(): OverpassResponseData {
        val nodes = linkedMapOf(99L to GeoPoint(49.0,20.0),3L to GeoPoint(50.0,20.01),
            2L to GeoPoint(50.0,20.02),8L to GeoPoint(50.0,20.03))
        return OverpassResponseData(nodes,listOf(
            OsmWay(1,listOf(3L,2L,8L),"tertiary","asphalt",WayDirection.BOTH),
            OsmWay(2,listOf(8L,3L),"tertiary","asphalt",WayDirection.FORWARD)))
    }

    @Test fun `owned graph releases source nodes while normal build leaves input intact`() {
        val source = data()
        val regular = OsmRoadGraph.build(source,RoutePreferences())
        assertEquals(4,source.nodes.size)
        val expectedOrder = source.nodes.keys.toList()
        val owned = OsmRoadGraph.buildOwned(source,RoutePreferences())
        assertTrue(source.nodes.isEmpty())
        assertEquals(expectedOrder,owned.nodes.keys.toList())
        assertEquals(regular.nodes,owned.nodes)
        assertEquals(regular.adjacency,owned.adjacency)
        assertEquals(regular.adjacency.entries.toList(),owned.adjacency.entries.toList())
    }

    @Test fun `adjacency map views distinguish isolated nodes and retain per-node edge order`() {
        val graph = OsmRoadGraph.build(data(),RoutePreferences())
        assertFalse(graph.adjacency.containsKey(99L))
        assertNull(graph.adjacency[99L])
        assertNull(graph.adjacency[-99L])
        assertEquals(listOf(2L),graph.adjacency.getValue(3L).map { it.toNodeId })
        assertEquals(listOf(3L,8L),graph.adjacency.getValue(2L).map { it.toNodeId })
        assertEquals(listOf(2L,3L),graph.adjacency.getValue(8L).map { it.toNodeId })
        val reference = graph.adjacency.mapValues { it.value.toList() }
        assertEquals(reference.entries,graph.adjacency.entries)
        assertEquals(reference.hashCode(),graph.adjacency.hashCode())
        assertThrows(NoSuchElementException::class.java) { OsmRoadGraph.build(OverpassResponseData(emptyMap(),emptyList()),RoutePreferences()).adjacency.entries.iterator().next() }
    }

    @Test fun `colliding Long keys preserve legacy hash map traversal order`() {
        val ids = (1L..200L).map { (it shl 32) or it }
        val nodes = ids.withIndex().associate { it.value to GeoPoint(50.0,20.0+it.index*0.00001) }
        val ways = listOf(OsmWay(1,ids,"tertiary","asphalt",WayDirection.BOTH))
        val oldOrder = HashMap<Long,Unit>(nodes.size)
        for (i in 0 until ids.lastIndex) { oldOrder.putIfAbsent(ids[i],Unit); oldOrder.putIfAbsent(ids[i+1],Unit) }
        val graph = OsmRoadGraph.build(OverpassResponseData(nodes,ways),RoutePreferences())
        assertEquals(oldOrder.keys.toList(),graph.adjacency.keys.toList())
    }
}
