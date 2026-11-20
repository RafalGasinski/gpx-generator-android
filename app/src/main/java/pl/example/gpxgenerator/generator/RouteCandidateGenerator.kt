package pl.example.gpxgenerator.generator

import android.content.Context
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.model.OsmRoadGraph
import pl.example.gpxgenerator.model.RoutePreferences
import pl.example.gpxgenerator.network.OverpassClient
import pl.example.gpxgenerator.network.OverpassDiagnostics
import java.io.IOException
import java.io.File
import pl.example.gpxgenerator.offline.packs.RoadPackReader
import pl.example.gpxgenerator.offline.packs.RoadPackReadStats
import pl.example.gpxgenerator.network.RoadBounds

data class RouteCandidate(
    val start: GeoPoint,
    val end: GeoPoint,
    val roadPoints: List<GeoPoint>,
    val preferences: RoutePreferences,
    val estimatedDistanceKm: Double,
    val trackPointCount: Int,
    val fromCache: Boolean = false,
    val executionTimeMs: Long = 0L,
    val fetchTimeMs: Long = 0L,
    val routerTimeMs: Long = 0L,
    val payloadSizeBytes: Long = 0L,
    val heapUsage: HeapUsage? = null,
    val graphBuildTimeMs: Long = 0L,
    val snapTimeMs: Long = 0L,
    val aStarTimeMs: Long = 0L,
    val startSnapDistanceKm: Double = 0.0,
    val endSnapDistanceKm: Double = 0.0,
    val overpassDiagnostics: OverpassDiagnostics? = null,
    val offlineDiagnostics: RoadPackReadStats? = null
)

object RouteCandidateGenerator {

    fun generateRealRoadRoute(
        context: Context,
        start: GeoPoint,
        end: GeoPoint,
        preferences: RoutePreferences,
        offlinePacks: List<File>? = null,
        onProgress: (String) -> Unit = {}
    ): RouteCandidate = HeapMonitor().use { memory ->
        val t0 = System.nanoTime()
        val prepared = prepareGraph(context, start, end, preferences, offlinePacks, memory, onProgress)

        onProgress("🔍 Wyznaczanie optymalnej ścieżki A* po drogach bocznych...")
        val roadRoute = RoadRoutePlanner.findPath(prepared.graph, start, end)
        val pathResult = roadRoute.path

        val t2 = System.nanoTime()
        val heapUsage = memory.finish()

        val fullRoadPoints = pathResult.pathPoints
        val totalTime = (t2 - t0) / 1_000_000
        val fetchTime = (prepared.dataFinishedNs - t0) / 1_000_000
        val routerTime = (t2 - prepared.dataFinishedNs) / 1_000_000

        onProgress("✅ Sukces! Wyznaczono trasę w %.2f s.".format(totalTime / 1000.0))

        RouteCandidate(
            start = fullRoadPoints.first(),
            end = fullRoadPoints.last(),
            roadPoints = fullRoadPoints,
            preferences = preferences,
            estimatedDistanceKm = pathResult.totalDistanceKm,
            trackPointCount = fullRoadPoints.size,
            fromCache = prepared.fromCache,
            executionTimeMs = totalTime,
            fetchTimeMs = fetchTime,
            routerTimeMs = routerTime,
            payloadSizeBytes = prepared.payloadSizeBytes,
            heapUsage = heapUsage,
            graphBuildTimeMs = prepared.graphBuildTimeMs,
            snapTimeMs = roadRoute.snapTimeMs,
            aStarTimeMs = roadRoute.aStarTimeMs,
            startSnapDistanceKm = roadRoute.startSnapDistanceKm,
            endSnapDistanceKm = roadRoute.endSnapDistanceKm,
            overpassDiagnostics = prepared.overpassDiagnostics,
            offlineDiagnostics = prepared.offlineDiagnostics
        )
    }

    private data class PreparedGraph(val graph: OsmRoadGraph, val fromCache: Boolean,
        val payloadSizeBytes: Long, val overpassDiagnostics: OverpassDiagnostics?,
        val offlineDiagnostics: RoadPackReadStats?, val dataFinishedNs: Long, val graphBuildTimeMs: Long)

    /** Keep source way lists out of the routing stack once the graph has been constructed. */
    private fun prepareGraph(context: Context, start: GeoPoint, end: GeoPoint,
        preferences: RoutePreferences, offlinePacks: List<File>?, memory: HeapMonitor,
        onProgress: (String) -> Unit): PreparedGraph {
        val offlineData = offlinePacks?.let { RoadPackReader.read(it, RoadBounds.around(start, end), onProgress) }
        val roads = offlineData?.roads ?: OverpassClient.fetchRoadsInBoundingBox(context, start, end, onProgress)
        val dataFinished = System.nanoTime()
        memory.sample()
        if (roads.ways.isEmpty()) {
            throw IOException("Pusta siatka dróg (węzły: ${roads.nodes.size}, drogi: 0).")
        }
        onProgress("🏗️ Budowanie grafu dróg (${roads.nodes.size} węzłów, ${roads.ways.size} odcinków)...")
        val graphStarted = System.nanoTime()
        val graph = OsmRoadGraph.build(roads, preferences)
        val graphFinished = System.nanoTime()
        memory.sample()
        return PreparedGraph(graph, roads.fromCache, roads.payloadSizeBytes, roads.diagnostics,
            offlineData?.stats, dataFinished, (graphFinished - graphStarted) / 1_000_000)
    }
}
