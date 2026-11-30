package pl.example.gpxgenerator.generator

import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.model.*
import pl.example.gpxgenerator.network.*

class RouteTraversalTest {
    private val nodes = (1L..4L).associateWith { GeoPoint(50.0, 20.0 + it * .01) }
    private fun graph() = OsmRoadGraph.build(OverpassResponseData(nodes,
        listOf(OsmWay(1, nodes.keys.toList(), "tertiary", "asphalt", WayDirection.BOTH))), RoutePreferences())

    private fun same(plain: AStarResult, traced: AStarResult) {
        assertNull(plain.traversals)
        assertEquals(plain.pathPoints, traced.pathPoints)
        assertEquals(plain.totalDistanceKm, traced.totalDistanceKm, 0.0)
        val traversals = requireNotNull(traced.traversals)
        assertEquals(traced.pathPoints, (listOf(traced.pathPoints.first()) + traversals.map { it.to })
            .fold(mutableListOf<GeoPoint>()) { points, point ->
                if (points.lastOrNull() != point) points.add(point)
                points
            })
        traced.locatedTraversals().forEach {
            assertEquals(it.traversal.from,traced.pathPoints[it.fromPathIndex])
            assertEquals(it.traversal.to,traced.pathPoints[it.toPathIndex])
        }
        traversals.zipWithNext().forEach { (a,b) -> assertEquals(a.to,b.from) }
        assertEquals(traced.totalDistanceKm, traversals.sumOf { it.edge.distanceKm }, 1e-10)
    }

    @Test fun `partial segment preserves original directed edge without changing GPX`() {
        val graph = graph()
        val a = GeoPoint(50.0,20.012)
        val b = GeoPoint(50.0,20.018)
        val plain = RoadRoutePlanner.findPath(graph,a,b).path
        val traced = RoadRoutePlanner.findPath(graph,a,b,captureTraversals = true).path
        same(plain,traced)
        val step = traced.traversals!!.single()
        assertTrue(step.edge.distanceKm < step.sourceEdge.distanceKm)
        assertSame(graph.adjacency.getValue(1L).first { it.toNodeId == 2L },step.sourceEdge)
        val reverse = RoadRoutePlanner.findPath(graph,b,a,captureTraversals = true).path
        assertEquals(2L,reverse.traversals!!.single().sourceEdge.fromNodeId)
        assertEquals(1L,reverse.traversals!!.single().sourceEdge.toNodeId)
    }

    @Test fun `repeated vias and visits retain occurrence order`() {
        val graph = graph()
        val a = nodes.getValue(1L)
        val b = nodes.getValue(4L)
        val vias = listOf(nodes.getValue(3L),nodes.getValue(3L),nodes.getValue(2L))
        val plain = ViaRoutePlanner.findPath(graph,a,b,vias)
        val traced = ViaRoutePlanner.findPath(graph,a,b,vias,captureTraversals = true)
        same(plain.path,traced.path)
        assertEquals(plain.viaPathIndices,traced.viaPathIndices)
        assertEquals(listOf(2L,3L,2L,3L,4L),traced.path.traversals!!.map { it.sourceEdge.toNodeId })
    }

    @Test fun `parallel equal cost edges retain the exact first chosen edge`() {
        val first = OsmGraphEdge(1,2,1.0,1.0,"tertiary")
        val second = first.copy(highwayType = "residential")
        val graph = OsmRoadGraph(nodes,mapOf(1L to listOf(first,second)))
        val plain = AStarRouter.findPath(graph,1,2)!!
        val traced = AStarRouter.findPath(graph,1,2,captureTraversals = true)!!
        same(plain,traced)
        assertSame(first,traced.traversals!!.single().sourceEdge)
    }

    @Test fun `one way loop is identical with capture and retains all directed segments`() {
        val start = GeoPoint(50.0,20.0)
        val plan = LoopRoutePlanner.plan(start,10.0,180.0)
        val via = plan.alternatives.first()
        val graph = OsmRoadGraph.build(OverpassResponseData(mapOf(1L to start,2L to via[0],3L to via[1]),
            listOf(OsmWay(1,listOf(1L,2L,3L,1L),"tertiary","asphalt",WayDirection.FORWARD))),RoutePreferences())
        val plain = LoopRoutePlanner.findPath(graph,plan)
        val traced = LoopRoutePlanner.findPath(graph,plan,captureTraversals = true)
        same(plain.route.path,traced.route.path)
        assertEquals(plain.route.viaPoints,traced.route.viaPoints)
        assertEquals(plain.attempts,traced.attempts)
        assertEquals(listOf(2L,3L,1L),traced.route.path.traversals!!.map { it.sourceEdge.toNodeId })
    }

    @Test fun `zero length journey has empty capture`() {
        val result = RoadRoutePlanner.findPath(graph(),nodes.getValue(1),nodes.getValue(1),captureTraversals = true)
        assertTrue(result.path.traversals!!.isEmpty())
    }
}
