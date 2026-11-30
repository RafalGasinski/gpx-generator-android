package pl.example.gpxgenerator.generator

import com.google.gson.GsonBuilder
import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.model.OsmRoadGraph
import pl.example.gpxgenerator.model.RoutePreferences
import pl.example.gpxgenerator.offline.packs.RoadPackReader
import pl.example.gpxgenerator.network.RoadBounds
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/** Only :app:profileRoadMemory executes this. HotSpot histograms request GC; never used in the app. */
class RoadMemoryProfile {
    private data class Snapshot(val stage: String, val liveBytes: Long, val liveObjects: Long,
        val usedHeapBytes: Long, val classBytes: Map<String, Long>, val classCounts: Map<String, Long>)
    private val output = File(requireNotNull(System.getProperty("road.profile.output"))).apply { mkdirs() }
    private val snapshots = ArrayList<Snapshot>()
    private val timesMs = linkedMapOf<String, Double>()

    @Test fun profileDefaultRoute() {
        val pack = File(requireNotNull(System.getProperty("road.profile.pack")))
        require(pack.isFile) { "Local pack missing: $pack" }
        val start = GeoPoint(49.9961, 20.0358)
        val end = GeoPoint(49.6892, 19.2058)
        try {
            // Dedicated roots and a separate preparation scope define what each snapshot retains.
            snapshot("baseline")
            val graph = prepareGraph(pack, start, end)
            roots = graph
            snapshot("graph_only")
            val (route, heap) = HeapMonitor().use { monitor ->
                val started = System.nanoTime()
                val route = RoadRoutePlanner.findPath(graph, start, end)
                timesMs["route"] = (System.nanoTime() - started) / 1e6
                route to monitor.finish()
            }
            roots = listOf(graph, route)
            snapshot("graph_and_result_after_gc")
            val original = File(requireNotNull(output.parentFile), "road-packs/beskidy-test-route.gpx").takeIf { it.isFile }
            if (original != null) compareTrack(route, original)
            assertTrue(route.path.totalDistanceKm in 80.0..160.0)
            val report = linkedMapOf<String, Any>(
                "environment" to "Local HotSpot JVM, 512 MiB heap; not Android. Histograms force GC only in this profiler.",
                "pack" to pack.canonicalPath, "snapshots" to snapshots,
                "routingObservedHeap" to heap, "timesMs" to timesMs, "distanceKm" to route.path.totalDistanceKm,
                "trackPoints" to route.path.pathPoints.size, "verifiedOriginalGpx" to (original != null),
                "nodes" to graph.nodes.size, "edges" to graph.adjacency.values.sumOf { it.size })
            output.resolve("report.json").writeText(GsonBuilder().setPrettyPrinting().create().toJson(report))
            println("Report: ${output.resolve("report.json")}")
            println("Route: ${route.path.totalDistanceKm} km, ${route.path.pathPoints.size} points")
        } finally { roots = null }
    }

    private fun prepareGraph(pack: File, start: GeoPoint, end: GeoPoint): OsmRoadGraph {
        val readStarted = System.nanoTime()
        val data = RoadPackReader.read(listOf(pack), RoadBounds.around(start, end))
        timesMs["read"] = (System.nanoTime() - readStarted) / 1e6
        roots = data
        snapshot("source_data")
        val graphStarted = System.nanoTime()
        val graph = OsmRoadGraph.buildOwned(data.roads, RoutePreferences(allowGravel = false))
        timesMs["graph"] = (System.nanoTime() - graphStarted) / 1e6
        roots = listOf(data, graph)
        snapshot("graph_with_source")
        return graph
    }

    private fun snapshot(stage: String) {
        // Android's compile bootclasspath has no java.management; access the desktop-only API reflectively.
        val factory = Class.forName("java.lang.management.ManagementFactory")
        val server = factory.getMethod("getPlatformMBeanServer").invoke(null)
        val objectName = Class.forName("javax.management.ObjectName")
        val name = objectName.getConstructor(String::class.java).newInstance("com.sun.management:type=DiagnosticCommand")
        val invoke = Class.forName("javax.management.MBeanServer").getMethod("invoke", objectName,
            String::class.java, Array<Any>::class.java, Array<String>::class.java)
        val histogram = invoke.invoke(server, name, "gcClassHistogram",
            arrayOf(emptyArray<String>()), arrayOf("[Ljava.lang.String;")) as String
        output.resolve("$stage.histogram.txt").writeText(histogram)
        val classBytes = linkedMapOf<String, Long>()
        val classCounts = linkedMapOf<String, Long>()
        val row = Regex("^\\s*\\d+:\\s+(\\d+)\\s+(\\d+)\\s+(\\S+).*$")
        for (line in histogram.lineSequence()) {
            val parsed = row.matchEntire(line) ?: continue
            classCounts[parsed.groupValues[3]] = parsed.groupValues[1].toLong()
            classBytes[parsed.groupValues[3]] = parsed.groupValues[2].toLong()
        }
        require(classBytes.isNotEmpty()) { "Unexpected HotSpot histogram output" }
        val runtime = Runtime.getRuntime()
        val result = Snapshot(stage, classBytes.values.sum(), classCounts.values.sum(),
            runtime.totalMemory() - runtime.freeMemory(), classBytes, classCounts)
        snapshots.add(result)
        println("$stage: %.2f MiB live, %,d objects".format(result.liveBytes / 1048576.0, result.liveObjects))
    }

    private fun compareTrack(route: RoadRouteResult, file: File) {
        val xml = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file)
        val points = xml.getElementsByTagNameNS("http://www.topografix.com/GPX/1/1", "trkpt")
        assertEquals(points.length, route.path.pathPoints.size)
        for (i in 0 until points.length) {
            val point = points.item(i) as Element
            assertEquals(GeoPoint(point.getAttribute("lat").toDouble(), point.getAttribute("lon").toDouble()), route.path.pathPoints[i])
        }
    }

    companion object {
        /** A deliberate strong root keeps each named dataset alive during its histogram. */
        @Volatile private var roots: Any? = null
    }
}
