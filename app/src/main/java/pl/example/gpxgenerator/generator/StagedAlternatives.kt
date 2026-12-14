package pl.example.gpxgenerator.generator

import pl.example.gpxgenerator.memory.RouteMemoryBudget
import java.io.IOException

/** Only the tracks and optional notes survive each callback. Never hold graphs for two stages. */
internal object StagedAlternatives {
    fun find(original: RouteCandidate, onProgress: (String) -> Unit = {},
             search: (RouteCandidate, (String) -> Unit) -> List<RouteCandidate>): List<RouteCandidate> {
        require(original.stages.isNotEmpty() && original.canFindAlternatives)
        val started = System.nanoTime()
        val targets = original.stages.map { StageTarget(it.end, it.helper) }
        val choices = mutableListOf<List<RouteCandidate>>()
        val accepted = mutableListOf<RouteCandidate>()
        val used = mutableListOf(TrackSegments(original.roadPoints))
        return HeapMonitor().use { memory ->
            // The first pass reloads and validates each graph once. Further combinations only merge tracks.
            for (pattern in 0..3) {
                if (accepted.size == 2) break
                if (pattern == 1 && choices.none { it.size > 1 }) break
                if (pattern == 2 && choices.count { it.size > 1 } < 2) break
                var index = 0
                val result = StagedRoutePlanner.generatePlan(original.start, targets, original.preferences, onProgress) {
                        _, _, anchor, _, progress ->
                    val i = index++
                    val stage = original.stages[i]
                    if (pattern == 0) {
                        memory.beginStage("Etap ${stage.number}")
                        val request = requireNotNull(stage.request)
                        if (i > 0 && request.anchors.first() != anchor) throw IOException("Niezgodne dopasowanie etapów.")
                        val offset = original.stages.getOrNull(i - 1)?.endPathIndex ?: 0
                        val points = original.roadPoints.subList(offset, stage.endPathIndex + 1)
                        val leg = RouteCandidate(stage.start, stage.end, points, original.preferences,
                            stage.distanceKm, points.size, alternativeRequest = request)
                        val options = search(leg, progress)
                        if (options.isEmpty() || options.any {
                                it.start != stage.start || it.end != stage.end || it.endAnchor != request.anchors.last() ||
                                    it.resourceWarning != null || it.roadbookSuppressed ||
                                    (original.roadbook != null && it.roadbook == null)
                            }) throw IOException("Nie udało się odtworzyć pełnego etapu.")
                        choices.add(options)
                    }
                    val pick = when (pattern) {
                        0, 1 -> pattern
                        else -> (i + pattern) % 2
                    }
                    choices[i].getOrElse(pick) { choices[i].first() }
                }
                RouteMemoryBudget.check("porównanie pełnych tras")
                if (result.start != original.start || result.end != original.end || result.viaPoints != original.viaPoints ||
                    result.estimatedDistanceKm > original.estimatedDistanceKm * RouteAlternatives.MAX_LENGTH_RATIO ||
                    used.any { it.overlap(result.roadPoints) > RouteAlternatives.MAX_OVERLAP }) continue
                accepted.add(result)
                if (accepted.size < 2) used.add(TrackSegments(result.roadPoints))
            }
            val heap = memory.finish()
            val elapsed = (System.nanoTime() - started) / 1_000_000
            accepted.map { it.copy(heapUsage = heap, executionTimeMs = elapsed,
                startSnapDistanceKm = original.startSnapDistanceKm, endSnapDistanceKm = original.endSnapDistanceKm,
                viaSnapDistancesKm = original.viaSnapDistancesKm, automaticStages = original.automaticStages) }
        }
    }
}
