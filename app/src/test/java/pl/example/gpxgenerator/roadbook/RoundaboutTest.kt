package pl.example.gpxgenerator.roadbook

import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.generator.*
import pl.example.gpxgenerator.model.*
import pl.example.gpxgenerator.network.*

class RoundaboutTest {
    private val center = GeoPoint(50.0,20.0)
    private val nodes = (1L..4L).associateWith { center.destinationPoint(.03,180.0 - (it-1)*90.0) } +
        (11L..14L).associateWith { center.destinationPoint(.12,180.0 - (it-11)*90.0) }
    private fun graph(inboundFirstExit: Boolean = false, split: Boolean = false): OsmRoadGraph {
        val ring = if (split) listOf(
            OsmWay(1,listOf(1L,2L,3L),"tertiary",null,WayDirection.FORWARD,isRoundabout = true),
            OsmWay(2,listOf(3L,4L,1L),"tertiary",null,WayDirection.FORWARD,isRoundabout = true)) else listOf(
            OsmWay(1,listOf(1L,2L,3L,4L,1L),"tertiary",null,WayDirection.FORWARD,isRoundabout = true))
        return OsmRoadGraph.build(OverpassResponseData(nodes,ring + (1L..4L).map {
            OsmWay(10+it,listOf(it+10,it),"tertiary",null,
                if (it == 2L && inboundFirstExit) WayDirection.FORWARD else WayDirection.BOTH)
        }),RoutePreferences())
    }
    private fun book(graph: OsmRoadGraph, from: Long = 11, to: Long = 13, via: List<GeoPoint> = emptyList()): Roadbook {
        val route = ViaRoutePlanner.findPath(graph,nodes.getValue(from),nodes.getValue(to),via,captureTraversals = true)
        return RoadbookGenerator.generate(graph,route.path,route.viaPathIndices)
    }

    @Test fun `whole ring passage is one instruction at entry with second exit`() {
        val book = book(graph())
        assertEquals(listOf(RoadbookManeuver.START,RoadbookManeuver.ROUNDABOUT,RoadbookManeuver.FINISH),book.instructions.map { it.maneuver })
        val note = book.instructions[1]
        assertEquals(2,note.roundabout!!.exitNumber)
        assertEquals(nodes.getValue(1),note.point)
        assertEquals(2,note.arms.size)
        assertEquals(180.0,note.arms.single { it.isEntry }.relativeBearing,.01)
        assertEquals(0.0,note.arms.single { it.isExit }.relativeBearing,.01)
    }

    @Test fun `entry road and inbound only connectors do not count as passed exits`() {
        assertEquals(1,book(graph(inboundFirstExit = true)).instructions[1].roundabout!!.exitNumber)
        assertEquals(1,book(graph(),to = 12).instructions[1].roundabout!!.exitNumber)
    }

    @Test fun `split ways and via on the ring stay one instruction`() {
        val book = book(graph(split = true),via = listOf(nodes.getValue(2)))
        val note = book.instructions.single { it.maneuver == RoadbookManeuver.ROUNDABOUT }
        assertEquals(2,note.roundabout!!.exitNumber)
        assertEquals(listOf(1),note.viaNumbers)
        assertEquals(3,book.instructions.size)
    }

    @Test fun `start or finish inside roundabout never invents exit ordinal`() {
        val start = book(graph(),from = 2)
        assertTrue(start.instructions[1].roundabout!!.startsInside)
        assertNull(start.instructions[1].roundabout!!.exitNumber)
        val finish = book(graph(),to = 3)
        assertTrue(finish.instructions[1].roundabout!!.endsInside)
        assertNull(finish.instructions[1].roundabout!!.exitNumber)
    }

    @Test fun `going around to the entry road counts it as the last exit`() {
        val book = book(graph(),to = 11,via = listOf(nodes.getValue(3)))
        assertEquals(4,book.instructions[1].roundabout!!.exitNumber)
        assertEquals(3,book.instructions.size)
    }

    @Test fun `roundabout metadata is optional for ordinary routing and does not change GPX`() {
        val data = OverpassResponseData(nodes.toMap(),listOf(OsmWay(1,listOf(1L,2L,3L),"tertiary",null,
            WayDirection.FORWARD,isRoundabout = true)))
        val plain = OsmRoadGraph.buildOwned(data,RoutePreferences())
        val detailed = graph()
        assertTrue(plain.roundaboutEdges.isEmpty())
        assertTrue(detailed.roundaboutEdges.isNotEmpty())
        val a = ViaRoutePlanner.findPath(detailed,nodes.getValue(11),nodes.getValue(13))
        val b = ViaRoutePlanner.findPath(detailed,nodes.getValue(11),nodes.getValue(13),captureTraversals = true)
        assertEquals(a.path.pathPoints,b.path.pathPoints)
        assertEquals(a.path.totalDistanceKm,b.path.totalDistanceKm,0.0)
    }
}
