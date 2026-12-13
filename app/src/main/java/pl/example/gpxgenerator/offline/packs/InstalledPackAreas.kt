package pl.example.gpxgenerator.offline.packs

import pl.example.gpxgenerator.location.SearchResultAddress
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.network.RoadBounds
import java.text.Collator
import java.util.Locale

internal data class InstalledPackArea(val pack: RoadPackInfo, val label: String, val regions: List<String>)

internal fun RoadPackCatalog.regionNamesByPack(): Map<String, List<String>> {
    val result = packs.associate { it.id to mutableListOf<String>() }
    for (region in regions) for (id in region.packIds) result.getValue(id).add(region.name)
    return result
}

internal val RoadPackInfo.catalogId get() = file.nameWithoutExtension.removePrefix("download-")

/** A shared file alone does not mean that its neighboring province is installed. */
internal fun RoadPackCatalog.completeRegionNames(installed: List<RoadPackInfo>): Set<String> {
    return completeRegionNames(regions.associate { it.name to it.packIds.toSet() }, installed)
}

internal fun completeRegionNames(selections: Map<String, Set<String>>, installed: List<RoadPackInfo>): Set<String> {
    val ids = installed.map { it.catalogId }.toSet()
    return selections.filterValues { it.isNotEmpty() && ids.containsAll(it) }.keys
}

private val subTileId = Regex("""pl-x(\d{4})-y(\d{4})-s(?:01|02)""")

// Smaller border tiles inherit the province selection of their original one-degree tile.
private fun regionsFor(id: String, byPack: Map<String, List<String>>): List<String> {
    byPack[id]?.let { return it }
    val match = subTileId.matchEntire(id) ?: return emptyList()
    val (x, y) = match.destructured
    val parent = "pl-x%04d-y%04d-s04".format(Locale.ROOT, x.toInt() / 4 * 4, y.toInt() / 4 * 4)
    return byPack[parent].orEmpty()
}

private fun RoadBounds.includes(point: GeoPoint): Boolean =
    point.latitude in minLat..maxLat && point.longitude in minLon..maxLon

internal fun installedPackAreas(
    packs: List<RoadPackInfo>,
    regionsByPack: Map<String, List<String>>,
    townsByImportance: List<SearchResultAddress>,
    displayRegionsByPack: Map<String, String> = emptyMap(),
    completeRegions: Set<String>? = null
): Map<String, List<InstalledPackArea>> {
    val order = Collator.getInstance(Locale.forLanguageTag("pl"))
    val groups = mutableMapOf<String, MutableList<InstalledPackArea>>()
    for (pack in packs) {
        val regions = regionsFor(pack.catalogId, regionsByPack).distinct().sortedWith(order)
        val label = if ('°' in pack.name) areaLabel(pack, townsByImportance) else pack.name
        val row = InstalledPackArea(pack, label, regions)
        // The catalog's region is a download selection (including routing margins),
        // whereas the bundled dominant province describes the physical file area.
        val eligible = if (completeRegions == null) regions else regions.filter { it in completeRegions }
        val dominant = displayRegionsByPack[pack.catalogId]
        val region = if (completeRegions == null) dominant ?: eligible.firstOrNull()
            else dominant?.takeIf { it in eligible } ?: eligible.firstOrNull()
        val group = region ?: "Pozostałe mapy"
        groups.getOrPut(group) { mutableListOf() }.add(row)
    }
    return groups.toSortedMap(compareBy<String> { it == "Pozostałe mapy" }.then(order))
        .mapValues { (_, rows) -> rows.sortedWith(compareBy(order) { it.label }) }
}

private fun areaLabel(pack: RoadPackInfo, towns: List<SearchResultAddress>): String {
    val names = towns.asSequence().filter { town ->
        pack.bounds.includes(town.point) && pack.coveredBounds.any { it.includes(town.point) }
    }.map { it.displayName }.distinct().take(2).toList()
    if (names.isNotEmpty()) return names.joinToString(" i ")
    val center = GeoPoint((pack.bounds.minLat + pack.bounds.maxLat) / 2, (pack.bounds.minLon + pack.bounds.maxLon) / 2)
    val nearest = towns.minByOrNull { center.distanceTo(it.point) }
    return if (nearest != null && center.distanceTo(nearest.point) <= 120)
        "W pobliżu miejscowości ${nearest.displayName}" else pack.name
}
