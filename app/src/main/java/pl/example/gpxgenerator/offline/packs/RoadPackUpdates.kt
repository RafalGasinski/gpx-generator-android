package pl.example.gpxgenerator.offline.packs

/** Preserve the footprint of installed maps when pack IDs or the grid change. */
internal fun RoadPackCatalog.updatePacks(installed: List<RoadPackInfo>, requested: List<RemoteRoadPack>): List<RemoteRoadPack> {
    val wanted = requested.map { it.id }.toSet()
    require(wanted.all { id -> packs.any { it.id == id } })
    val current = packs.associateBy { it.id }
    val unchanged = installed.filter { current[it.catalogId]?.coveredBounds == it.coveredBounds }
        .map { it.catalogId }.toSet()
    val remapped = installed.filter { it.catalogId !in unchanged }
    return packs.filter { pack ->
        pack.id in wanted || pack.id in unchanged || remapped.any { old ->
            old.coveredBounds.any { a -> pack.coveredBounds.any { b ->
                a.minLat < b.maxLat && b.minLat < a.maxLat && a.minLon < b.maxLon && b.minLon < a.maxLon
            } }
        }
    }
}

internal fun RoadPackCatalog.hasUpdates(installed: List<RoadPackInfo>, currentIds: Set<String>, installedRelease: String?): Boolean {
    if (installed.isEmpty()) return false
    if (installedRelease != null && installedRelease != release) return true
    return installed.any { it.catalogId !in currentIds }
}
