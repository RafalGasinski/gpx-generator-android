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

    private fun prepare(pack: File, bounds: RoadBounds): OsmRoadGraph {
        val data = RoadPackReader.read(listOf(pack),bounds)
        return OsmRoadGraph.buildOwned(data.roads,RoutePreferences(allowGravel = false))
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

    @Test fun checkTownStopsAndSouthLoops() {
        val pack = File(requireNotNull(System.getProperty("road.check.pack")))
        checkDefaultTrack(pack)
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
