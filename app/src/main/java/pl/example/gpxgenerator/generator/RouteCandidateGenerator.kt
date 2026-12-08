package pl.example.gpxgenerator.generator

import pl.example.gpxgenerator.memory.RouteMemoryBudget
import pl.example.gpxgenerator.roadbook.Roadbook
import pl.example.gpxgenerator.roadbook.RoadbookGenerator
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
    val offlineDiagnostics: RoadPackReadStats? = null,
    val viaPoints: List<GeoPoint> = emptyList(),
    val viaSnapDistancesKm: List<Double> = emptyList(),
    val loopTargetKm: Double? = null,
    val loopRepeatedFraction: Double? = null,
    val traversals: List<RouteTraversal>? = null,
    val roadbook: Roadbook? = null,
    val roadbookTimeMs: Long = 0,
    val borderPreparationTimeMs: Long = 0,
    val graphAreaInsideBorders: Boolean = false
)

object RouteCandidateGenerator {

    fun generateRealRoadRoute(
        context: Context,
        start: GeoPoint,
        end: GeoPoint,
        preferences: RoutePreferences,
        offlinePacks: List<File>? = null,
        viaPoints: List<GeoPoint> = emptyList(),
        loopPlan: LoopRoutePlanner.Plan? = null,
        captureTraversals: Boolean = false,
        generateRoadbook: Boolean = false,
        onProgress: (String) -> Unit = {}
    ): RouteCandidate = RouteMemoryBudget.run {
        HeapMonitor().use { memory ->
            val t0 = System.nanoTime()
            require(viaPoints.size <= ViaRoutePlanner.MAX_VIA_POINTS) { "Maksymalnie ${ViaRoutePlanner.MAX_VIA_POINTS} punktów via." }
            require(loopPlan == null || (loopPlan.start == start && viaPoints.isEmpty())) { "Pętla używa własnych punktów pomocniczych." }
            onProgress("Sprawdzanie dozwolonego obszaru granic...")
            val borderPolicy = pl.example.gpxgenerator.borders.CountryBoundaryAssets.policy(
                context, start, preferences.allowSchengenCrossings)
            borderPolicy.validateStop(start, "Start")
            viaPoints.forEachIndexed { index, point -> borderPolicy.validateStop(point, "Via ${index + 1}") }
            borderPolicy.validateStop(end, "Meta")
            val borderPreparationMs = (System.nanoTime() - t0) / 1_000_000
            val bounds = loopPlan?.bounds ?: RoadBounds.around(listOf(start) + viaPoints + end)
            val prepared = prepareGraph(context, bounds, preferences, offlinePacks, memory, onProgress, generateRoadbook, borderPolicy)

            onProgress("🔍 Wyznaczanie optymalnej ścieżki A* po drogach bocznych...")
            val collectEdges = captureTraversals || generateRoadbook
            val loop = loopPlan?.let { LoopRoutePlanner.findPath(prepared.graph, it, captureTraversals = collectEdges, onProgress = onProgress) }
            val roadRoute = loop?.route ?: ViaRoutePlanner.findPath(prepared.graph, start, end, viaPoints, adaptStops = true, captureTraversals = collectEdges, onProgress = onProgress)
            val pathResult = roadRoute.path
            borderPolicy.validateRoute(pathResult.pathPoints)

            val routingFinished = System.nanoTime()
            val roadbook = if (generateRoadbook) {
                onProgress("Przygotowanie instrukcji roadbooka...")
                RoadbookGenerator.generate(prepared.graph, pathResult, roadRoute.viaPathIndices)
            } else null
            val t2 = System.nanoTime()
            val roadbookTime = if (generateRoadbook) (t2 - routingFinished) / 1_000_000 else 0L
            RouteMemoryBudget.check("przygotowanie wyniku na mapie", pathResult.pathPoints.size * 80L)
            val heapUsage = memory.finish()

            val fullRoadPoints = pathResult.pathPoints
            val totalTime = (t2 - t0) / 1_000_000
            val fetchTime = (prepared.dataFinishedNs - t0) / 1_000_000
            val routerTime = (routingFinished - prepared.dataFinishedNs) / 1_000_000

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
                offlineDiagnostics = prepared.offlineDiagnostics,
                viaPoints = roadRoute.viaPoints,
                viaSnapDistancesKm = roadRoute.viaSnapDistancesKm,
                loopTargetKm = loopPlan?.targetKm,
                loopRepeatedFraction = loop?.repeatedFraction,
                traversals = if (captureTraversals) pathResult.traversals else null,
                roadbook = roadbook,
                roadbookTimeMs = roadbookTime,
                borderPreparationTimeMs = borderPreparationMs,
                graphAreaInsideBorders = prepared.graphAreaInsideBorders
            )
        }
    }

    private data class PreparedGraph(val graph: OsmRoadGraph, val fromCache: Boolean,
        val payloadSizeBytes: Long, val overpassDiagnostics: OverpassDiagnostics?,
        val offlineDiagnostics: RoadPackReadStats?, val dataFinishedNs: Long, val graphBuildTimeMs: Long,
        val graphAreaInsideBorders: Boolean)

    /** Keep source way lists out of the routing stack once the graph has been constructed. */
    private fun prepareGraph(context: Context, bounds: RoadBounds,
        preferences: RoutePreferences, offlinePacks: List<File>?, memory: HeapMonitor,
        onProgress: (String) -> Unit, generateRoadbook: Boolean,
        borderPolicy: pl.example.gpxgenerator.borders.SchengenBorderPolicy): PreparedGraph {
        RouteMemoryBudget.check("odczyt danych")
        val offlineData = offlinePacks?.let { RoadPackReader.read(it, bounds, borderPolicy, onProgress) }
        val roads = offlineData?.roads ?: OverpassClient.fetchRoadsInBoundingBox(context, bounds, onProgress)
        val dataFinished = System.nanoTime()
        memory.sample()
        if (roads.ways.isEmpty()) {
            throw IOException("Pusta siatka dróg (węzły: ${roads.nodes.size}, drogi: 0).")
        }
        onProgress("🏗️ Budowanie grafu dróg (${roads.nodes.size} węzłów, ${roads.ways.size} odcinków)...")
        val graphStarted = System.nanoTime()
        RouteMemoryBudget.check("budowanie grafu")
        val segmentFilter = borderPolicy.graphSegmentFilter(roads.nodes)
        val graph = OsmRoadGraph.buildOwned(roads, preferences, includeRoadbookMetadata = generateRoadbook,
            segmentAllowed = segmentFilter)
        val graphFinished = System.nanoTime()
        memory.sample()
        return PreparedGraph(graph, roads.fromCache, roads.payloadSizeBytes, roads.diagnostics,
            offlineData?.stats, dataFinished, (graphFinished - graphStarted) / 1_000_000, segmentFilter == null)
    }
}
