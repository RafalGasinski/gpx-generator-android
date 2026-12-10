package pl.example.gpxgenerator.generator

import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.gpx.GpxExporter
import pl.example.gpxgenerator.model.*
import pl.example.gpxgenerator.network.*
import pl.example.gpxgenerator.offline.packs.MissingRoadPackCoverage
import pl.example.gpxgenerator.offline.packs.RoadPackReadStats
import pl.example.gpxgenerator.roadbook.*
import java.io.IOException
import java.io.InterruptedIOException
import javax.xml.parsers.DocumentBuilderFactory

class StagedRoutePlannerTest {
    private val preferences = RoutePreferences()
    private val start = GeoPoint(50.0, 20.002)
    private val via = GeoPoint(50.0, 20.005)
    private val end = GeoPoint(50.0, 20.018)

    private fun graph(reverseOrder: Boolean = false, firstId: Long = 1): OsmRoadGraph {
        val entries = (0..2).map { firstId + it to GeoPoint(50.0, 20.0 + it * .01) }
        val nodes = (if (reverseOrder) entries.reversed() else entries).toMap()
        val road = OsmWay(1, (0..2).map { firstId + it }, "tertiary", "asphalt", WayDirection.FORWARD)
        return OsmRoadGraph.build(OverpassResponseData(nodes, listOf(road)), preferences)
    }

    private fun leg(graph: OsmRoadGraph, from: GeoPoint, to: GeoPoint, anchor: RoadAnchor?): RouteCandidate {
        val route = RoadRoutePlanner.findPath(graph, from, to, startAnchor = anchor, captureTraversals = true)
        val path = route.path
        return RouteCandidate(path.pathPoints.first(), path.pathPoints.last(), path.pathPoints, preferences,
            path.totalDistanceKm, path.pathPoints.size, executionTimeMs = 100, fetchTimeMs = 50,
            startSnapDistanceKm = route.startSnapDistanceKm, endSnapDistanceKm = route.endSnapDistanceKm,
            heapUsage = HeapUsage(8, 16, 24, 256, 100, mapOf("Budowanie grafu" to 24)),
            offlineDiagnostics = RoadPackReadStats(1, 1, 10, 20, 50, graph.nodes.size, 1, emptyList()),
            endAnchor = route.endAnchor, traversals = path.traversals,
            roadbook = RoadbookGenerator.generate(graph, path))
    }

    @Test fun independentlyBuiltGraphsJoinAtTheExactProjectionAndExportOneTrack() {
        var calls = 0
        val result = StagedRoutePlanner.generate(start, end, listOf(via), preferences) { from, to, anchor, _ ->
            calls++
            if (calls == 1) assertNull(anchor)
            else {
                assertNotNull(anchor)
                assertEquals(anchor!!.point, from)
            }
            leg(graph(reverseOrder = calls == 2), from, to, anchor)
        }
        assertEquals(2, calls)
        assertEquals(2, result.stages.size)
        assertEquals(result.stages.first().end, result.stages.last().start)
        assertEquals(listOf(result.stages.first().end), result.viaPoints)
        assertEquals(1, result.roadPoints.count { it == result.viaPoints.single() })
        assertEquals(4, result.roadPoints.size)
        assertEquals(6, result.offlineDiagnostics!!.nodes)
        assertEquals(200L, result.stages.sumOf { it.executionTimeMs })
        assertEquals(listOf(24L, 24L), result.stages.map { it.heapUsage!!.sampledMaxBytes })
        val book = result.roadbook!!
        assertEquals(1, book.instructions.count { it.maneuver == RoadbookManeuver.START })
        assertEquals(1, book.instructions.count { it.maneuver == RoadbookManeuver.FINISH })
        val viaNote = book.instructions.single { it.maneuver == RoadbookManeuver.VIA }
        assertEquals(listOf(1), viaNote.viaNumbers)
        assertEquals(result.viaPoints.single(), result.roadPoints[viaNote.pathIndex])
        assertEquals(result.estimatedDistanceKm, book.totalDistanceKm, 0.0)
        for (i in 1 until book.instructions.size) {
            assertTrue(book.instructions[i].distanceKm >= book.instructions[i - 1].distanceKm)
            assertEquals(book.instructions[i].distanceKm - book.instructions[i - 1].distanceKm,
                book.instructions[i].distanceFromPreviousKm, 0.00000001)
        }
        val xml = GpxExporter.exportToGpxString(result)
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(xml.byteInputStream())
        val ns = "http://www.topografix.com/GPX/1/1"
        assertEquals(1, doc.getElementsByTagNameNS(ns, "trk").length)
        assertEquals(1, doc.getElementsByTagNameNS(ns, "trkseg").length)
        assertEquals(result.roadPoints.size, doc.getElementsByTagNameNS(ns, "trkpt").length)
    }

    @Test fun aMissingSharedRoadCannotBeReplacedBySnappingToAnotherRoad() {
        var calls = 0
        val error = assertThrows(IOException::class.java) {
            StagedRoutePlanner.generate(start, end, listOf(via), preferences) { from, to, anchor, _ ->
                calls++
                leg(graph(firstId = if (calls == 1) 1 else 100), from, to, anchor)
            }
        }
        assertTrue(error.message!!.contains("Etap 2/2"))
        assertTrue(error.message!!.contains("wspólnej drogi"))
    }

    @Test fun changedGeometryOfTheSameRoadIsRejectedAtTheBoundary() {
        val first = leg(graph(), start, via, null)
        val changed = first.endAnchor!!.copy(fromPoint = GeoPoint(49.0, 20.0))
        val error = assertThrows(IOException::class.java) {
            leg(graph(), first.end, end, changed)
        }
        assertTrue(error.message!!.contains("geometria"))
    }

    @Test fun pinnedStartRespectsTheDirectionOfAOneWayRoad() {
        val first = leg(graph(), start, via, null)
        assertThrows(IOException::class.java) {
            leg(graph(true), first.end, start, first.endAnchor)
        }
    }

    @Test fun stageFailureKeepsItsCoverageTypeAndDoesNotProduceAPartialResult() {
        var calls = 0
        val error = assertThrows(MissingRoadPackCoverage::class.java) {
            StagedRoutePlanner.generate(start, end, listOf(via), preferences) { from, to, anchor, _ ->
                calls++
                if (calls == 2) throw MissingRoadPackCoverage("Brak paczki")
                leg(graph(), from, to, anchor)
            }
        }
        assertTrue(error.message!!.contains("Etap 2/2"))
    }

    @Test fun resourceLimitIdentifiesTheOversizedLeg() {
        val assessment = pl.example.gpxgenerator.memory.RouteResourcePolicy.assess(2_000_000, 220_000, 512L * 1048576)
        var calls = 0
        val error = assertThrows(pl.example.gpxgenerator.memory.RouteResourcesException::class.java) {
            StagedRoutePlanner.generate(start, end, listOf(via), preferences) { from, to, anchor, _ ->
                if (++calls == 2) throw pl.example.gpxgenerator.memory.RouteResourcesException(assessment)
                leg(graph(), from, to, anchor)
            }
        }
        assertSame(assessment, error.assessment)
        assertEquals("Etap 2/2", error.stageLabel)
    }

    @Test fun aSuppressedRoadbookInAnyLegDisablesTheCombinedRoadbook() {
        val assessment = pl.example.gpxgenerator.memory.RouteResourcePolicy.assess(1_600_000, 170_000, 512L * 1048576)
        var calls = 0
        val result = StagedRoutePlanner.generate(start, end, listOf(via), preferences) { from, to, anchor, _ ->
            val candidate = leg(graph(), from, to, anchor)
            if (++calls == 1) candidate.copy(roadbook = null, roadbookSuppressed = true, resourceWarning = assessment)
            else candidate
        }
        assertTrue(result.roadbookSuppressed)
        assertSame(assessment, result.resourceWarning)
        assertNull(result.roadbook)
        assertEquals(2, result.stages.size)
        assertEquals(result.stages[0].end, result.stages[1].start)
    }

    @Test fun cancellationStopsBeforeTheNextLeg() {
        var calls = 0
        try {
            assertThrows(InterruptedIOException::class.java) {
                StagedRoutePlanner.generate(start, end, listOf(via), preferences) { from, to, anchor, _ ->
                    calls++
                    leg(graph(), from, to, anchor).also { Thread.currentThread().interrupt() }
                }
            }
        } finally {
            Thread.interrupted()
        }
        assertEquals(1, calls)
    }

    @Test fun allFiveViaPointsUseSeparateLegsAndConsecutiveNumbers() {
        val stops = (1..5).map { GeoPoint(50.0, 20.003 + it * .002) }
        val result = StagedRoutePlanner.generate(start, end, stops, preferences) { from, to, anchor, _ ->
            leg(graph(), from, to, anchor)
        }
        assertEquals(6, result.stages.size)
        assertEquals(5, result.viaPoints.size)
        assertEquals((1..5).toList(), result.roadbook!!.instructions.flatMap { it.viaNumbers })
        assertEquals((1..6).toList(), result.stages.map { it.number })
    }
}
