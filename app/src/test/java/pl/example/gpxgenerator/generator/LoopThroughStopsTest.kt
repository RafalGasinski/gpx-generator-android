package pl.example.gpxgenerator.generator

import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.model.*
import pl.example.gpxgenerator.network.*

class LoopThroughStopsTest {
    private val start = GeoPoint(50.0,20.0)
    private val a = GeoPoint(49.99,19.99)
    private val b = GeoPoint(49.99,20.01)
    private val spurA = GeoPoint(49.989,19.989)
    private val spurB = GeoPoint(49.989,20.011)
    private fun graph(): OsmRoadGraph = OsmRoadGraph.build(OverpassResponseData(
        mapOf(1L to start,2L to a,3L to b,4L to spurA,5L to spurB),listOf(
            OsmWay(1,listOf(1L,2L,3L,1L),"tertiary","asphalt",WayDirection.BOTH),
            OsmWay(2,listOf(2L,4L),"residential","asphalt",WayDirection.BOTH),
            OsmWay(3,listOf(3L,5L),"residential","asphalt",WayDirection.BOTH))),RoutePreferences())

    @Test fun `automatic points move from spur ends to their through junctions`() {
        val graph = graph()
        val route = ViaRoutePlanner.findPath(graph,start,start,listOf(spurA,spurB))
        assertEquals(listOf(a,b),LoopThroughStops.relocate(route))
        val corrected = ViaRoutePlanner.findConstrained(graph,start,LoopThroughStops.relocate(route)!!,{true},onProgress = {})
        assertEquals(listOf(start,a,b,start),corrected.path.pathPoints)
        assertEquals(corrected.viaPoints,LoopThroughStops.relocate(corrected))
        assertTrue(corrected.path.totalDistanceKm < route.path.totalDistanceKm)
    }

    @Test fun `manual itinerary continues to visit the explicitly requested spur ends`() {
        val route = ViaRoutePlanner.findPath(graph(),start,start,listOf(spurA,spurB),adaptStops = true)
        assertEquals(listOf(spurA,spurB),route.viaPoints)
        assertTrue(route.path.pathPoints.containsAll(listOf(spurA,spurB)))
        route.viaPathIndices.forEach { index ->
            assertEquals(route.path.pathPoints[index - 1],route.path.pathPoints[index + 1])
        }
    }

    private fun track(points: List<GeoPoint>, indices: List<Int>) = ItineraryResult(
        AStarResult(points,10.0),0.0,0.0,indices.map { points[it] },List(indices.size){0.0},0,0,indices)

    @Test fun `whole multi segment excursion is moved to divergence point`() {
        val mid = GeoPoint(49.9895,19.9895)
        val route = track(listOf(start,a,mid,spurA,mid,a,b,start),listOf(3,6))
        assertEquals(listOf(a,b),LoopThroughStops.relocate(route))
    }

    @Test fun `hairpin geometry without retracing the same segment remains a valid via`() {
        val exit = GeoPoint(49.9901,19.9901)
        val route = track(listOf(start,a,spurA,exit,b,start),listOf(2,4))
        assertEquals(route.viaPoints,LoopThroughStops.relocate(route))
    }

    @Test fun `out and back collapsing onto start is rejected instead of creating phantom loop`() {
        assertNull(LoopThroughStops.relocate(track(listOf(start,a,spurA,a,start),listOf(2))))
    }
}
