package pl.example.gpxgenerator.offline.packs

import pl.example.gpxgenerator.network.RoadBounds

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
    fun select(query: RoadBounds, catalog: RoadPackCatalog, installedIds: Set<String>,
               otherInstalledBounds: List<RoadBounds> = emptyList()): RoutePackSelection {
        require(query.minLat.isFinite() && query.maxLat.isFinite() && query.minLon.isFinite() && query.maxLon.isFinite())
        require(query.minLat < query.maxLat && query.minLon < query.maxLon)
        val relevant = catalog.packs.filter { p ->
            query.minLat < p.bounds.maxLat && query.maxLat > p.bounds.minLat &&
                query.minLon < p.bounds.maxLon && query.maxLon > p.bounds.minLon
        }.distinctBy { it.id }
        val installed = otherInstalledBounds + relevant.filter { it.id in installedIds }.map { it.bounds }
        val covered = RoadPackReader.covers(query,installed)
        val missing = if (covered) emptyList() else relevant.filter { pack ->
            pack.id !in installedIds && !RoadPackReader.covers(RoadBounds(
                maxOf(query.minLat,pack.bounds.minLat),maxOf(query.minLon,pack.bounds.minLon),
                minOf(query.maxLat,pack.bounds.maxLat),minOf(query.maxLon,pack.bounds.maxLon)),installed)
        }
        return RoutePackSelection(query,relevant,missing,covered,
            RoadPackReader.covers(query,installed+relevant.map { it.bounds }))
    }
}
