package pl.example.gpxgenerator.offline.packs

import pl.example.gpxgenerator.network.RoadBounds
import pl.example.gpxgenerator.borders.SchengenBorderPolicy

/** Geometry-only planning: no HTTP, graph loading, or routing decisions.
 * Uses the same union coverage check as the pack reader, so holes are not hidden
 * by the combined outer bbox. Grid boundary contact alone needs no download.
 */
data class RoutePackSelection(
    val query: RoadBounds,
    val relevant: List<RemoteRoadPack>,
    val missing: List<RemoteRoadPack>,
    val installedCoverage: Boolean,
    val availableCoverage: Boolean
) {
    val downloadBytes: Long get() = missing.sumOf { it.sizeBytes }
}

object RoadPackSelector {
    /** Check each stage separately. Empty space between stages does not need map files. */
    fun selectAreas(areas: List<RoadBounds>, catalog: RoadPackCatalog?, installedIds: Set<String>,
                    installed: List<RoadBounds>, policy: SchengenBorderPolicy?): RoutePackSelection {
        require(areas.isNotEmpty())
        val selections = areas.map { select(it, catalog, installedIds, installed, policy) }
        if (selections.size == 1) return selections.single()
        val envelope = RoadBounds(areas.minOf { it.minLat }, areas.minOf { it.minLon },
            areas.maxOf { it.maxLat }, areas.maxOf { it.maxLon })
        return RoutePackSelection(envelope, selections.flatMap { it.relevant }.distinctBy { it.id },
            selections.flatMap { it.missing }.distinctBy { it.id },
            selections.all { it.installedCoverage }, selections.all { it.availableCoverage })
    }

    fun select(query: RoadBounds, catalog: RoadPackCatalog?, installedIds: Set<String>,
               otherInstalledBounds: List<RoadBounds> = emptyList(), borderPolicy: SchengenBorderPolicy? = null): RoutePackSelection {
        require(query.minLat.isFinite() && query.maxLat.isFinite() && query.minLon.isFinite() && query.maxLon.isFinite())
        require(query.minLat < query.maxLat && query.minLon < query.maxLon)
        val relevant = catalog?.packs.orEmpty().filter { pack ->
            RoadPackReader.overlaps(query, pack.bounds) && pack.coveredBounds.any { RoadPackReader.overlaps(query, it) }
        }.distinctBy { it.id }
        val installed = otherInstalledBounds + relevant.filter { it.id in installedIds }.flatMap { it.coveredBounds }
        val covered = RoadPackReader.covers(query,installed,borderPolicy)
        val missing = if (covered) emptyList() else relevant.filter { pack ->
            pack.id !in installedIds && pack.coveredBounds.any { area ->
                RoadPackReader.overlaps(query, area) &&
                    !RoadPackReader.covers(RoadPackReader.intersection(query, area), installed, borderPolicy)
            }
        }
        return RoutePackSelection(query,relevant,missing,covered,
            RoadPackReader.covers(query,installed+relevant.flatMap { it.coveredBounds }, borderPolicy))
    }
}
