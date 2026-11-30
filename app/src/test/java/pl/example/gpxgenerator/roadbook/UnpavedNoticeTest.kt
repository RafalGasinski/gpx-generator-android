package pl.example.gpxgenerator.roadbook

import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.generator.*
import pl.example.gpxgenerator.model.*
import pl.example.gpxgenerator.network.*

class UnpavedNoticeTest {
    private val nodes = (1L..5L).associateWith { GeoPoint(50.0,20.0 + it*.001) }
    private fun data(first: String? = "asphalt", second: String? = "gravel", last: String? = second) =
        OverpassResponseData(nodes,listOf(
            OsmWay(1,listOf(1L,2L),"tertiary",first,WayDirection.BOTH),
            OsmWay(2,listOf(2L,3L),"tertiary",second,WayDirection.BOTH),
            OsmWay(3,listOf(3L,4L,5L),"tertiary",last,WayDirection.BOTH)))
    private fun book(data: OverpassResponseData, via: List<GeoPoint> = emptyList()): Roadbook {
        val graph = OsmRoadGraph.build(data,RoutePreferences(allowGravel = true))
        val plain = ViaRoutePlanner.findPath(graph,nodes.getValue(1),nodes.getValue(5),via)
        val route = ViaRoutePlanner.findPath(graph,nodes.getValue(1),nodes.getValue(5),via,captureTraversals = true)
        val book = RoadbookGenerator.generate(graph,route.path,route.viaPathIndices)
        assertEquals(plain.path.pathPoints,route.path.pathPoints)
        assertEquals(plain.path.totalDistanceKm,book.totalDistanceKm,0.0)
        assertEquals(book.totalDistanceKm,book.instructions.sumOf { it.distanceFromPreviousKm },1e-10)
        return book
    }

    @Test fun `entering unpaved creates instruction even without an intersection`() {
        val notes = book(data()).instructions
        assertEquals(3,notes.size)
        assertEquals(SurfaceNotice.ENTER_UNPAVED,notes[1].surfaceNotice)
        assertEquals(nodes.getValue(2),notes[1].point)
        assertEquals(RoadbookManeuver.STRAIGHT,notes[1].maneuver)
        assertTrue(notes[1].distanceKm > 0)
    }

    @Test fun `different unpaved surfaces and intermediate via do not repeat entry`() {
        val notes = book(data(second="gravel",last="dirt"),listOf(nodes.getValue(3))).instructions
        assertEquals(1,notes.count { it.surfaceNotice == SurfaceNotice.ENTER_UNPAVED })
        assertEquals(listOf(1),notes.single { it.point == nodes.getValue(3) }.viaNumbers)
    }

    @Test fun `start on unpaved uses start notice only`() {
        for (surface in listOf("unpaved","gravel","fine_gravel","compacted","dirt","earth","ground","grass","sand","mud","pebblestone","woodchips")) {
            val notes = book(data(first=surface,second=surface)).instructions
            assertEquals(SurfaceNotice.START_UNPAVED,notes.first().surfaceNotice)
            assertEquals(2,notes.size)
        }
    }

    @Test fun `unknown surface and track category are not evidence of unpaved`() {
        val original = data(first=null,second=null)
        val unknown = original.copy(ways=original.ways.map { it.copy(highwayType="track") })
        assertTrue(book(unknown).instructions.all { it.surfaceNotice == null })
        val notes = book(data(second=null,last="gravel")).instructions
        assertEquals(nodes.getValue(3),notes.single { it.surfaceNotice == SurfaceNotice.ENTER_UNPAVED }.point)
    }

    @Test fun `entry annotation is combined with via and not filtered out`() {
        val notes = book(data(),listOf(nodes.getValue(2))).instructions
        assertEquals(3,notes.size)
        assertEquals(listOf(1),notes[1].viaNumbers)
        assertEquals(SurfaceNotice.ENTER_UNPAVED,notes[1].surfaceNotice)
    }

    @Test fun `plain GPX has no surface index and disabled gravel excludes unpaved`() {
        val plainData = data().copy(nodes=nodes.toMap())
        val graph = OsmRoadGraph.buildOwned(plainData,RoutePreferences(allowGravel=true))
        assertTrue(graph.unpavedEdges.isEmpty())
        val paved = OsmRoadGraph.build(data(),RoutePreferences(allowGravel=false))
        assertTrue(paved.unpavedEdges.isEmpty())
        assertFalse(paved.adjacency.containsKey(4L))
    }

    @Test fun `start snapped in middle of unpaved uses original edge metadata`() {
        val graph = OsmRoadGraph.build(data(first="gravel"),RoutePreferences(allowGravel=true))
        val route = RoadRoutePlanner.findPath(graph,GeoPoint(50.0,20.0015),GeoPoint(50.0,20.0045),captureTraversals=true)
        val book = RoadbookGenerator.generate(graph,route.path)
        assertEquals(SurfaceNotice.START_UNPAVED,book.instructions.first().surfaceNotice)
        assertEquals(2,book.instructions.size)
    }

    @Test fun `exit to unpaved is attached to roundabout instruction`() {
        val center = GeoPoint(50.0,20.0)
        val nodes = mapOf(1L to center.destinationPoint(.03,180.0),2L to center.destinationPoint(.03,90.0),
            3L to center.destinationPoint(.03,0.0),4L to center.destinationPoint(.03,270.0),
            11L to center.destinationPoint(.1,180.0),12L to center.destinationPoint(.1,90.0))
        val graph = OsmRoadGraph.build(OverpassResponseData(nodes,listOf(
            OsmWay(1,listOf(1L,2L,3L,4L,1L),"tertiary","asphalt",WayDirection.FORWARD,isRoundabout=true),
            OsmWay(2,listOf(11L,1L),"tertiary","asphalt",WayDirection.BOTH),
            OsmWay(3,listOf(2L,12L),"track","gravel",WayDirection.BOTH))),RoutePreferences(allowGravel=true))
        val route = RoadRoutePlanner.findPath(graph,nodes.getValue(11),nodes.getValue(12),captureTraversals=true)
        val book = RoadbookGenerator.generate(graph,route.path)
        assertEquals(3,book.instructions.size)
        assertEquals(RoadbookManeuver.ROUNDABOUT,book.instructions[1].maneuver)
        assertEquals(SurfaceNotice.ROUNDABOUT_EXIT_UNPAVED,book.instructions[1].surfaceNotice)
        assertEquals(1,book.instructions[1].roundabout!!.exitNumber)
    }
}
