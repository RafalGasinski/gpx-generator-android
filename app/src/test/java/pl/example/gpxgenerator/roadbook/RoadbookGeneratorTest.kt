package pl.example.gpxgenerator.roadbook

import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.generator.*
import pl.example.gpxgenerator.model.*
import pl.example.gpxgenerator.network.*

class RoadbookGeneratorTest {
    private val center = GeoPoint(50.0,20.0)
    private val south = center.destinationPoint(.1,180.0)
    private val north = center.destinationPoint(.1,0.0)
    private val west = center.destinationPoint(.1,270.0)
    private val east = center.destinationPoint(.1,90.0)
    private val nodes = mapOf(1L to south,2L to center,3L to north,4L to west,5L to east)
    private fun graph(inboundWest: Boolean = false) = OsmRoadGraph.build(OverpassResponseData(nodes,listOf(
        OsmWay(1,listOf(1L,2L,3L),"tertiary","asphalt",WayDirection.BOTH),
        OsmWay(2,listOf(4L,2L),"tertiary","asphalt",if (inboundWest) WayDirection.FORWARD else WayDirection.BOTH),
        OsmWay(3,listOf(2L,5L),"tertiary","asphalt",WayDirection.BOTH))),RoutePreferences())
    private fun route(graph: OsmRoadGraph, end: GeoPoint) = RoadRoutePlanner.findPath(graph,south,end,captureTraversals = true).path

    @Test fun `crossroads yields straight instruction with four arms`() {
        val graph = graph()
        val path = route(graph,north)
        val book = RoadbookGenerator.generate(graph,path)
        assertEquals(listOf(RoadbookManeuver.START,RoadbookManeuver.STRAIGHT,RoadbookManeuver.FINISH),book.instructions.map { it.maneuver })
        val note = book.instructions[1]
        assertEquals(4,note.arms.size)
        assertEquals(180.0,note.arms.single { it.isEntry }.relativeBearing,0.01)
        assertEquals(0.0,note.arms.single { it.isExit }.relativeBearing,0.01)
        assertEquals(1,note.pathIndex)
        assertEquals(.1,note.distanceKm,1e-4)
        assertEquals(path.totalDistanceKm,book.totalDistanceKm,0.0)
        assertEquals(book.totalDistanceKm,book.instructions.sumOf { it.distanceFromPreviousKm },1e-10)
    }

    @Test fun `left and right use arrival bearing not geographic north`() {
        val graph = graph()
        assertEquals(RoadbookManeuver.LEFT,RoadbookGenerator.generate(graph,route(graph,west)).instructions[1].maneuver)
        assertEquals(RoadbookManeuver.RIGHT,RoadbookGenerator.generate(graph,route(graph,east)).instructions[1].maneuver)
        val path = RoadRoutePlanner.findPath(graph,west,north,captureTraversals = true).path
        val note = RoadbookGenerator.generate(graph,path).instructions[1]
        assertEquals(RoadbookManeuver.LEFT,note.maneuver)
        assertEquals(270.0,note.arms.single { it.isExit }.relativeBearing,0.01)
    }

    @Test fun `inbound only arm is visible`() {
        val graph = graph(inboundWest = true)
        val book = RoadbookGenerator.generate(graph,route(graph,north))
        assertEquals(4,book.instructions[1].arms.size)
    }

    @Test fun `bent degree two road is not an intersection`() {
        val graph = OsmRoadGraph.build(OverpassResponseData(nodes,listOf(
            OsmWay(1,listOf(1L,2L,4L),"tertiary","asphalt",WayDirection.BOTH))),RoutePreferences())
        val book = RoadbookGenerator.generate(graph,route(graph,west))
        assertEquals(listOf(RoadbookManeuver.START,RoadbookManeuver.FINISH),book.instructions.map { it.maneuver })
    }

    @Test fun `interior via reversal is explicit and repeated visits have separate mileage`() {
        val graph = graph()
        val via = center.destinationPoint(.04,0.0)
        val path = ViaRoutePlanner.findPath(graph,south,south,listOf(via,via),captureTraversals = true)
        val book = RoadbookGenerator.generate(graph,path.path,path.viaPathIndices)
        val turn = book.instructions.single { it.maneuver == RoadbookManeuver.U_TURN }
        assertEquals(listOf(1,2),turn.viaNumbers)
        assertTrue(turn.arms.any { it.isEntry && it.isExit })
        val visits = book.instructions.filter { it.point == center }
        assertEquals(1,visits.size) // A second straight confirmation only 40 m after the U-turn is redundant.
        assertTrue(turn.distanceKm > visits[0].distanceKm)
        assertEquals(path.path.totalDistanceKm,book.instructions.last().distanceKm,0.0)
    }

    @Test fun `via on simple road is an instruction without creating a turn`() {
        val graph = OsmRoadGraph.build(OverpassResponseData(nodes,listOf(
            OsmWay(1,listOf(1L,2L,3L),"tertiary","asphalt",WayDirection.BOTH))),RoutePreferences())
        val path = ViaRoutePlanner.findPath(graph,south,north,listOf(center),captureTraversals = true)
        val book = RoadbookGenerator.generate(graph,path.path,path.viaPathIndices)
        assertEquals(RoadbookManeuver.VIA,book.instructions[1].maneuver)
        assertEquals(listOf(1),book.instructions[1].viaNumbers)
    }

    @Test fun `partial segment has only start and finish and result holds no graph`() {
        val graph = graph()
        val start = center.destinationPoint(.02,180.0)
        val end = center.destinationPoint(.08,180.0)
        val path = RoadRoutePlanner.findPath(graph,start,end,captureTraversals = true).path
        val before = graph.adjacency.mapValues { it.value.toList() }
        val book = RoadbookGenerator.generate(graph,path)
        assertEquals(2,book.instructions.size)
        assertEquals(before,graph.adjacency)
        assertEquals(path.pathPoints.first(),book.instructions.first().point)
        assertEquals(path.pathPoints.last(),book.instructions.last().point)
        assertFalse(book.warnings.isEmpty())
    }

    @Test fun `missing edge capture is rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            RoadbookGenerator.generate(graph(),AStarResult(listOf(south),0.0))
        }
    }

    @Test fun `zero journey emits start and finish without invalid numbers`() {
        val graph = graph()
        val path = RoadRoutePlanner.findPath(graph,south,south,captureTraversals = true).path
        val book = RoadbookGenerator.generate(graph,path)
        assertEquals(2,book.instructions.size)
        assertTrue(book.instructions.all { it.distanceKm == 0.0 && it.distanceFromPreviousKm == 0.0 })
    }
}
