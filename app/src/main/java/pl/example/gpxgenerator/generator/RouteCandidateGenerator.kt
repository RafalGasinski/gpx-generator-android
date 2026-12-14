package pl.example.gpxgenerator.generator

import pl.example.gpxgenerator.memory.RouteMemoryBudget
import pl.example.gpxgenerator.memory.RouteResourcePolicy
import pl.example.gpxgenerator.memory.RouteResourceLevel
import pl.example.gpxgenerator.memory.RouteResourceAssessment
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

/** Present only when the track came from the user's saved routes, without a new routing run. */
data class SavedGpxOrigin(val id: String, val name: String, val savedAt: Long)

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
    val graphAreaInsideBorders: Boolean = false,
    val endAnchor: RoadAnchor? = null,
    val stages: List<RouteStageReport> = emptyList(),
    val resourceWarning: RouteResourceAssessment? = null,
    val roadbookSuppressed: Boolean = false,
    val resourceConfirmationTimeMs: Long = 0,
    val savedGpx: SavedGpxOrigin? = null,
    val alternativeRequest: AlternativeRequest? = null,
    val automaticStages: Boolean = false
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
        staged: Boolean = false,
        automaticStages: Boolean = staged && viaPoints.isEmpty(),
        startAnchor: RoadAnchor? = null,
        confirmResourceWarning: (RouteResourceAssessment) -> Boolean = { false },
        onProgress: (String) -> Unit = {}
    ): RouteCandidate = RouteMemoryBudget.run {
        if (staged) {
            require(loopPlan == null && (automaticStages || viaPoints.isNotEmpty())) { "Wybierz automatyczny podział lub dodaj via." }
            val targets = if (automaticStages)
                AutomaticStages.plan(start, viaPoints, end, Runtime.getRuntime().maxMemory())
            else (viaPoints + end).map { StageTarget(it) }
            require(startAnchor == null)
            val installed = offlinePacks?.map { file ->
                val meta = RoadPackReader.inspect(file)
                pl.example.gpxgenerator.offline.packs.RoadPackInfo(file, meta.name, file.length(),
                    meta.bounds, meta.createdAt, meta.coveredBounds)
            }
            var stageRoadbook = generateRoadbook
            return@run StagedRoutePlanner.generatePlan(start, targets, preferences, onProgress, automaticStages) {
                    from, target, anchor, canSplit, progress ->
                val to = target.point
                val area = target.boundsFrom(from, anchor?.through == true)
                val selected = installed?.let { RoadPackReader.selectFilesForBounds(it, area) }
                generateSingle(context, from, to, preferences, selected, area,
                    captureTraversals = captureTraversals, generateRoadbook = stageRoadbook,
                    startAnchor = anchor, helperTarget = target.helper,
                    confirmResourceWarning = if (canSplit) ({ false }) else confirmResourceWarning, onProgress = progress).also {
                    if (it.roadbookSuppressed) stageRoadbook = false
                }
            }
        }
        val bounds = loopPlan?.bounds ?: RoadBounds.around(listOf(start) + viaPoints + end)
        generateSingle(context, start, end, preferences, offlinePacks, bounds, captureTraversals, generateRoadbook,
            startAnchor, false, confirmResourceWarning, onProgress, viaPoints, loopPlan)
    }

    private fun generateSingle(
        context: Context, start: GeoPoint, end: GeoPoint, preferences: RoutePreferences,
        offlinePacks: List<File>?, bounds: RoadBounds, captureTraversals: Boolean, generateRoadbook: Boolean,
        startAnchor: RoadAnchor?, helperTarget: Boolean, confirmResourceWarning: (RouteResourceAssessment) -> Boolean,
        onProgress: (String) -> Unit, viaPoints: List<GeoPoint> = emptyList(), loopPlan: LoopRoutePlanner.Plan? = null
    ): RouteCandidate {
        return HeapMonitor().use { memory ->
            val t0 = System.nanoTime()
            require(viaPoints.size <= ViaRoutePlanner.MAX_VIA_POINTS) { "Maksymalnie ${ViaRoutePlanner.MAX_VIA_POINTS} punktów via." }
            require(loopPlan == null || (loopPlan.start == start && viaPoints.isEmpty())) { "Pętla używa własnych punktów pomocniczych." }
            onProgress("Sprawdzanie dozwolonego obszaru granic...")
            val borderPolicy = pl.example.gpxgenerator.borders.CountryBoundaryAssets.policy(
                context, start, preferences.allowSchengenCrossings)
            borderPolicy.validateStop(start, "Start")
            viaPoints.forEachIndexed { index, point -> borderPolicy.validateStop(point, "Via ${index + 1}") }
            if (!helperTarget) borderPolicy.validateStop(end, "Meta")
            val borderPreparationMs = (System.nanoTime() - t0) / 1_000_000
            memory.beginStage("Odczyt danych")
            val prepared = prepareGraph(context, bounds, preferences, offlinePacks, memory, onProgress, generateRoadbook, borderPolicy, confirmResourceWarning)

            onProgress("🔍 Wyznaczanie optymalnej ścieżki A* po drogach bocznych...")
            memory.beginStage("Dopasowanie i routing")
            val collectEdges = captureTraversals || prepared.roadbookEnabled
            val loop = loopPlan?.let { LoopRoutePlanner.findPath(prepared.graph, it, captureTraversals = collectEdges, onProgress = onProgress) }
            val roadRoute = if (helperTarget)
                AutomaticStages.routeToHelper(prepared.graph, start, end, startAnchor, collectEdges, onProgress)
            else loop?.route ?: ViaRoutePlanner.findPath(prepared.graph, start, end, viaPoints,
                adaptStops = true, captureTraversals = collectEdges, onProgress = onProgress, startAnchor = startAnchor)
            val pathResult = roadRoute.path
            borderPolicy.validateRoute(pathResult.pathPoints)

            val routingFinished = System.nanoTime()
            memory.beginStage("Roadbook i wynik")
            val roadbook = if (prepared.roadbookEnabled) {
                onProgress("Przygotowanie instrukcji roadbooka...")
                RoadbookGenerator.generate(prepared.graph, pathResult, roadRoute.viaPathIndices)
            } else null
            val t2 = System.nanoTime()
            val roadbookTime = if (prepared.roadbookEnabled) (t2 - routingFinished) / 1_000_000 else 0L
            RouteMemoryBudget.check("przygotowanie wyniku na mapie", pathResult.pathPoints.size * 80L)
            val heapUsage = memory.finish()

            val fullRoadPoints = pathResult.pathPoints
            val totalTime = (t2 - t0 - prepared.confirmationTimeNs) / 1_000_000
            val fetchTime = (prepared.dataFinishedNs - t0) / 1_000_000
            val routerTime = (routingFinished - prepared.dataFinishedNs - prepared.confirmationTimeNs) / 1_000_000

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
                graphAreaInsideBorders = prepared.graphAreaInsideBorders,
                endAnchor = roadRoute.endAnchor,
                resourceWarning = prepared.resourceWarning,
                roadbookSuppressed = generateRoadbook && !prepared.roadbookEnabled,
                resourceConfirmationTimeMs = prepared.confirmationTimeNs / 1_000_000,
                alternativeRequest = if (prepared.resourceWarning == null)
                    AlternativeRequest(start, bounds, offlinePacks, roadRoute.anchors, loopPlan, loop?.targetIndex ?: -1)
                else null
            )
        }
    }

    internal fun findAlternatives(context: Context, original: RouteCandidate,
                                  onProgress: (String) -> Unit): List<RouteCandidate> = RouteMemoryBudget.run {
        require(original.canFindAlternatives)
        val withBook = original.roadbook != null
        if (original.stages.isEmpty()) findOnGraph(context, original, withBook, false, onProgress)
        else StagedAlternatives.find(original, onProgress) { leg, progress ->
            findOnGraph(context, leg, withBook, true, progress)
        }
    }

    private fun findOnGraph(context: Context, original: RouteCandidate, withBook: Boolean, stage: Boolean,
                            onProgress: (String) -> Unit): List<RouteCandidate> {
        val request = requireNotNull(original.alternativeRequest)
        return HeapMonitor().use { memory ->
            val start = System.nanoTime()
            val policy = pl.example.gpxgenerator.borders.CountryBoundaryAssets.policy(
                context, request.start, original.preferences.allowSchengenCrossings)
            val borderMs = (System.nanoTime() - start) / 1_000_000
            memory.beginStage("Odczyt danych")
            // Reassess the new data before graph allocation. Neither warning level can be overridden here.
            val prepared = prepareGraph(context, request.bounds, original.preferences, request.offlinePacks, memory,
                onProgress, withBook, policy, { false })
            memory.beginStage("Alternatywy i roadbooki")
            val choices = RouteAlternatives.find(prepared.graph, original, policy::validateRoute, onProgress, stage, withBook)
            val heap = memory.finish()
            val end = System.nanoTime()
            choices.map { it.copy(fromCache = prepared.fromCache, heapUsage = heap,
                executionTimeMs = (end - start) / 1_000_000,
                fetchTimeMs = (prepared.dataFinishedNs - start) / 1_000_000,
                routerTimeMs = (end - prepared.dataFinishedNs) / 1_000_000,
                payloadSizeBytes = prepared.payloadSizeBytes, overpassDiagnostics = prepared.overpassDiagnostics,
                offlineDiagnostics = prepared.offlineDiagnostics, graphBuildTimeMs = prepared.graphBuildTimeMs,
                borderPreparationTimeMs = borderMs, graphAreaInsideBorders = prepared.graphAreaInsideBorders) }
        }
    }

    private data class PreparedGraph(val graph: OsmRoadGraph, val fromCache: Boolean,
        val payloadSizeBytes: Long, val overpassDiagnostics: OverpassDiagnostics?,
        val offlineDiagnostics: RoadPackReadStats?, val dataFinishedNs: Long, val graphBuildTimeMs: Long,
        val graphAreaInsideBorders: Boolean, val roadbookEnabled: Boolean,
        val resourceWarning: RouteResourceAssessment?, val confirmationTimeNs: Long)

    /** Keep source way lists out of the routing stack once the graph has been constructed. */
    private fun prepareGraph(context: Context, bounds: RoadBounds,
        preferences: RoutePreferences, offlinePacks: List<File>?, memory: HeapMonitor,
        onProgress: (String) -> Unit, generateRoadbook: Boolean,
        borderPolicy: pl.example.gpxgenerator.borders.SchengenBorderPolicy,
        confirmResourceWarning: (RouteResourceAssessment) -> Boolean): PreparedGraph {
        RouteMemoryBudget.check("odczyt danych")
        val offlineData = offlinePacks?.let { RoadPackReader.read(it, bounds, borderPolicy, onProgress, preferences) }
        val roads = offlineData?.roads ?: OverpassClient.fetchRoadsInBoundingBox(context, bounds, onProgress)
        val dataFinished = System.nanoTime()
        memory.sample()
        if (roads.ways.isEmpty()) {
            throw IOException("Pusta siatka dróg (węzły: ${roads.nodes.size}, drogi: 0).")
        }
        val resources = RouteResourcePolicy.assess(roads.nodes.size, roads.ways.size, Runtime.getRuntime().maxMemory())
        val confirmationStarted = System.nanoTime()
        RouteResourcePolicy.checkBeforeGraph(resources, confirmResourceWarning)
        val confirmationTimeNs = System.nanoTime() - confirmationStarted
        val roadbookEnabled = generateRoadbook && resources.level == RouteResourceLevel.NORMAL
        onProgress("🏗️ Budowanie grafu dróg (${roads.nodes.size} węzłów, ${roads.ways.size} odcinków)...")
        memory.beginStage("Budowanie grafu")
        val graphStarted = System.nanoTime()
        RouteMemoryBudget.check("budowanie grafu")
        val segmentFilter = borderPolicy.graphSegmentFilter(roads.nodes)
        val graph = OsmRoadGraph.buildOwned(roads, preferences, includeRoadbookMetadata = roadbookEnabled,
            segmentAllowed = segmentFilter)
        val graphFinished = System.nanoTime()
        memory.sample()
        return PreparedGraph(graph, roads.fromCache, roads.payloadSizeBytes, roads.diagnostics,
            offlineData?.stats, dataFinished, (graphFinished - graphStarted) / 1_000_000, segmentFilter == null,
            roadbookEnabled, resources.takeIf { it.level == RouteResourceLevel.WARNING }, confirmationTimeNs)
    }
}
