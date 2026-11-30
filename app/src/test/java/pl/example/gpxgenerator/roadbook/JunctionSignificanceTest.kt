package pl.example.gpxgenerator.roadbook

import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.generator.*
import pl.example.gpxgenerator.model.*
import pl.example.gpxgenerator.network.*

class JunctionSignificanceTest {
    private val origin = GeoPoint(50.0,20.0)
    private fun graph(nodes: Map<Long,GeoPoint>, vararg ways: OsmWay) =
        OsmRoadGraph.build(OverpassResponseData(nodes,ways.toList()),RoutePreferences())
    private fun way(id: Long, vararg nodes: Long, highway: String = "tertiary") =
        OsmWay(id,nodes.toList(),highway,null,WayDirection.BOTH)
    private fun book(graph: OsmRoadGraph, start: Long, end: Long, via: List<GeoPoint> = emptyList()): Roadbook {
        val plain = ViaRoutePlanner.findPath(graph,graph.nodes.getValue(start),graph.nodes.getValue(end),via)
        val captured = ViaRoutePlanner.findPath(graph,graph.nodes.getValue(start),graph.nodes.getValue(end),via,captureTraversals = true)
        val book = RoadbookGenerator.generate(graph,captured.path,captured.viaPathIndices)
        assertEquals(plain.path.pathPoints,captured.path.pathPoints)
        assertEquals(plain.path.totalDistanceKm,book.totalDistanceKm,0.0)
        assertEquals((1..book.instructions.size).toList(),book.instructions.map { it.number })
        assertEquals(book.totalDistanceKm,book.instructions.sumOf { it.distanceFromPreviousKm },1e-10)
        return book
    }

    @Test fun `minor side roads every thirty metres do not create boxes`() {
        val nodes = (1L..5L).associateWith { origin.destinationPoint(it*.03,0.0) } +
            (11L..13L).associateWith { origin.destinationPoint((it-9)*.03,0.0).destinationPoint(.02,90.0) }
        val graph = graph(nodes,way(1,1,2,3,4,5),way(2,2,11,highway="residential"),
            way(3,3,12,highway="track"),way(4,4,13,highway="living_street"))
        assertEquals(listOf(RoadbookManeuver.START,RoadbookManeuver.FINISH),book(graph,1,5).instructions.map { it.maneuver })
    }

    @Test fun `straight T junction with same category does not need a decision`() {
        val graph = graph(mapOf(1L to origin.destinationPoint(.1,180.0),2L to origin,
            3L to origin.destinationPoint(.1,0.0),4L to origin.destinationPoint(.1,90.0)),
            way(1,1,2,3),way(2,2,4))
        assertEquals(2,book(graph,1,3).instructions.size)
    }

    @Test fun `real turns thirty metres apart both remain`() {
        val nodes = mapOf(1L to origin.destinationPoint(.1,180.0),2L to origin,
            3L to origin.destinationPoint(.03,90.0),4L to origin.destinationPoint(.03,90.0).destinationPoint(.1,0.0),
            5L to origin.destinationPoint(.1,0.0),6L to origin.destinationPoint(.15,90.0))
        val graph = graph(nodes,way(1,1,2,3,4),way(2,2,5),way(3,3,6))
        val notes = book(graph,1,4).instructions
        assertEquals(listOf(RoadbookManeuver.START,RoadbookManeuver.RIGHT,RoadbookManeuver.LEFT,RoadbookManeuver.FINISH),notes.map { it.maneuver })
        assertTrue(notes[2].distanceFromPreviousKm < .031)
    }

    @Test fun `gentle symmetric fork is retained even with almost straight chosen direction`() {
        val nodes = mapOf(1L to origin.destinationPoint(.1,180.0),2L to origin,
            3L to origin.destinationPoint(.1,15.0),4L to origin.destinationPoint(.1,345.0))
        val graph = graph(nodes,way(1,1,2,3),way(2,2,4))
        assertEquals(3,book(graph,1,3).instructions.size)
    }

    @Test fun `dense straight major crossroads are spaced but later confirmation remains`() {
        val nodes = linkedMapOf<Long,GeoPoint>()
        val ways = mutableListOf(way(1,1,2,3,4,5))
        for ((index,km) in listOf(0.0,.03,.06,.33,.4).withIndex()) {
            val id = index+1L
            val p = origin.destinationPoint(km,0.0)
            nodes[id] = p
            if (id in 2L..4L) {
                nodes[id+10] = p.destinationPoint(.05,90.0)
                nodes[id+20] = p.destinationPoint(.05,270.0)
                ways.add(way(id+1,id+10,id,id+20))
            }
        }
        val notes = book(graph(nodes,*ways.toTypedArray()),1,5).instructions
        assertEquals(listOf(0,1,3,4),notes.map { it.pathIndex })
    }

    @Test fun `crossing larger road is retained even shortly after another instruction`() {
        val nodes = mapOf(1L to origin,2L to origin.destinationPoint(.03,0.0),
            3L to origin.destinationPoint(.06,0.0),4L to origin.destinationPoint(.1,0.0),
            12L to origin.destinationPoint(.03,0.0).destinationPoint(.05,90.0),
            13L to origin.destinationPoint(.06,0.0).destinationPoint(.05,90.0))
        val graph = graph(nodes,way(1,1,2,3,4,highway="residential"),
            way(2,2,12,highway="secondary"),way(3,3,13,highway="secondary"))
        assertEquals(4,book(graph,1,4).instructions.size)
    }

    @Test fun `user via survives suppression of side road confirmations`() {
        val nodes = mapOf(1L to origin.destinationPoint(.1,180.0),2L to origin,
            3L to origin.destinationPoint(.1,0.0),4L to origin.destinationPoint(.1,90.0))
        val graph = graph(nodes,way(1,1,2,3),way(2,2,4,highway="track"))
        val notes = book(graph,1,3,listOf(origin)).instructions
        assertEquals(3,notes.size)
        assertEquals(listOf(1),notes[1].viaNumbers)
    }
}
