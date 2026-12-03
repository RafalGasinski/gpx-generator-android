package pl.example.gpxgenerator.generator

import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.memory.RouteMemoryBudget
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import pl.example.gpxgenerator.model.*
import pl.example.gpxgenerator.network.RoadBounds
import pl.example.gpxgenerator.offline.packs.RoadPackReader
import java.io.File

/** Opt-in check with approximate town centres, not the user's exact geocoder coordinates. */
class LocalRoadRoutingCheck {
    private val start = GeoPoint(49.974,19.828)
    private val wadowice = GeoPoint(49.883,19.493)

    private fun prepare(pack: File, bounds: RoadBounds, allowGravel: Boolean = false): OsmRoadGraph {
        val data = RoadPackReader.read(listOf(pack),bounds)
        return OsmRoadGraph.buildOwned(data.roads,RoutePreferences(allowGravel = allowGravel), includeRoadbookMetadata = true)
    }

    private fun checkTownRoute(pack: File) {
        val graph = prepare(pack,RoadBounds.around(start,wadowice))
        val route = ViaRoutePlanner.findPath(graph,start,wadowice,adaptStops = true)
        println("Town route (request bbox): ${route.path.totalDistanceKm} km, snap ${route.startSnapDistanceKm}/${route.endSnapDistanceKm} km")
        assertTrue(route.startSnapDistanceKm <= 1.0 && route.endSnapDistanceKm <= 1.0)
    }

    private fun checkCityVias(pack: File) {
        val origin = GeoPoint(49.9961,20.0358)
        val destination = GeoPoint(49.6892,19.2058)
        val graph = prepare(pack,RoadBounds.around(listOf(origin,start,wadowice,destination)))
        val itinerary = ViaRoutePlanner.findPath(graph,origin,destination,listOf(start,wadowice),adaptStops = true)
        println("Two city vias: ${itinerary.path.totalDistanceKm} km, snaps ${itinerary.viaSnapDistancesKm}")
        assertEquals(2,itinerary.viaPoints.size)
    }

    private fun checkDefaultTrack(pack: File) = RouteMemoryBudget.run { HeapMonitor().use { monitor ->
        val start = GeoPoint(49.9961,20.0358)
        val end = GeoPoint(49.6892,19.2058)
        val graph = prepare(pack,RoadBounds.around(start,end))
        val route = RoadRoutePlanner.findPath(graph,start,end)
        val traced = RoadRoutePlanner.findPath(graph,start,end,captureTraversals = true)
        assertNull(route.path.traversals)
        assertEquals(route.path.pathPoints,traced.path.pathPoints)
        assertEquals(route.path.totalDistanceKm,traced.path.totalDistanceKm,0.0)
        assertEquals(route.path.pathPoints.size - 1,traced.path.traversals!!.size)
        val bookStarted = System.nanoTime()
        val book = pl.example.gpxgenerator.roadbook.RoadbookGenerator.generate(graph,traced.path)
        val bookMs = (System.nanoTime() - bookStarted) / 1_000_000
        assertEquals(traced.path.totalDistanceKm,book.totalDistanceKm,0.0)
        assertTrue(book.instructions.zipWithNext().all { (a,b) -> a.pathIndex <= b.pathIndex && a.distanceKm <= b.distanceKm })
        assertTrue(book.instructions.all { it.point == traced.path.pathPoints[it.pathIndex] })
        println("Roundabouts: ${book.instructions.count { it.maneuver == pl.example.gpxgenerator.roadbook.RoadbookManeuver.ROUNDABOUT }}")
        println("Roadbook: ${book.instructions.size} notes in $bookMs ms; mileage and GPX indices verified")
        println("Roadbook capture: ${traced.path.traversals!!.size} traversals, identical GPX and distance")
        val reference = File(requireNotNull(requireNotNull(pack.parentFile).parentFile),".artifacts/road-packs/beskidy-test-route.gpx")
        require(reference.isFile) { "Reference GPX missing: $reference" }
        val xml = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(reference)
        val nodes = xml.getElementsByTagNameNS("http://www.topografix.com/GPX/1/1","trkpt")
        val expected = (0 until nodes.length).map { index ->
            val element = nodes.item(index) as Element
            GeoPoint(element.getAttribute("lat").toDouble(),element.getAttribute("lon").toDouble())
        }
        assertEquals(expected,route.path.pathPoints)
        assertEquals(100.58715812394955,route.path.totalDistanceKm,0.0)
        println("Default route: ${expected.size} GPX points identical; distance bit-for-bit unchanged")
        val heap = monitor.finish()
        println("Default pipeline heap: sampled ${heap.sampledMaxBytes / 1048576.0} MiB / limit ${heap.limitBytes / 1048576.0} MiB (read + graph + routing + XML check, no forced GC)")
    } }

    private fun checkGravelRoadbook(pack: File) {
        val start = GeoPoint(49.9961,20.0358)
        val end = GeoPoint(49.6892,19.2058)
        val graph = prepare(pack,RoadBounds.around(start,end),allowGravel = true)
        val route = ViaRoutePlanner.findPath(graph,start,end,adaptStops = true,captureTraversals = true)
        val book = pl.example.gpxgenerator.roadbook.RoadbookGenerator.generate(graph,route.path)
        assertTrue(graph.unpavedEdges.isNotEmpty())
        assertEquals(route.path.totalDistanceKm,book.totalDistanceKm,0.0)
        assertTrue(book.instructions.all { it.point == route.path.pathPoints[it.pathIndex] })
        println("Gravel roadbook: ${book.instructions.size} notes, ${book.instructions.count { it.surfaceNotice != null }} surface notices; ${graph.unpavedEdges.size} unpaved edges indexed")
    }

    private fun checkSplitRelease(pack: File) {
        val root = File(pack.parentFile,"r2-upload")
        val catalog = pl.example.gpxgenerator.offline.packs.RoadPackCatalogCodec.parse(File(root,"catalog/regions.json").readText())
        val files = catalog.packs.map { File(root,it.path) }.sortedBy { it.name }
        assertEquals(3,files.size)
        for (file in files) RoadPackReader.inspect(file,verifyContent = true)
        val start = GeoPoint(49.9961,20.0358)
        val end = GeoPoint(49.6892,19.2058)
        val bounds = RoadBounds.around(start,end)
        assertThrows(java.io.IOException::class.java) { RoadPackReader.read(listOf(files[1],files[2]),bounds) }
        val data = RoadPackReader.read(files,bounds)
        val graph = OsmRoadGraph.buildOwned(data.roads,RoutePreferences(allowGravel=false))
        val route = RoadRoutePlanner.findPath(graph,start,end)
        val reference = File(requireNotNull(pack.parentFile).parentFile,".artifacts/road-packs/beskidy-test-route.gpx")
        val xml = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(reference)
        val nodes = xml.getElementsByTagNameNS("http://www.topografix.com/GPX/1/1","trkpt")
        val expected = (0 until nodes.length).map {
            val node = nodes.item(it) as Element
            GeoPoint(node.getAttribute("lat").toDouble(),node.getAttribute("lon").toDouble())
        }
        assertEquals(expected,route.path.pathPoints)
        assertEquals(100.58715812394955,route.path.totalDistanceKm,0.0)
        println("Three split packs: complete coverage, missing region rejected, ${expected.size} identical GPX points")
    }

    @Test fun checkTownStopsAndSouthLoops() {
        val pack = File(requireNotNull(System.getProperty("road.check.pack")))
        checkSplitRelease(pack)
        checkDefaultTrack(pack)
        checkGravelRoadbook(pack)
        checkTownRoute(pack)
        checkCityVias(pack)
        val meta = RoadPackReader.inspect(pack)
        var successes = 0
        for (km in listOf(10.0,20.0,25.0,100.0)) {
            val plan = LoopRoutePlanner.plan(start,km,180.0)
            assertTrue("Pack must cover $km km loop envelope",meta.bounds.contains(plan.bounds))
            val route = LoopRoutePlanner.findPath(prepare(pack,plan.bounds),plan)
            println("Loop $km: ${route.route.path.totalDistanceKm} km, repeated ${route.repeatedFraction}")
            assertEquals(route.route.path.pathPoints.first(),route.route.path.pathPoints.last())
            assertEquals("Automatic stops must be through points",route.route.viaPoints,LoopThroughStops.relocate(route.route))
            successes++
        }
        assertEquals("All four local south loops must work",4,successes)
    }
}
