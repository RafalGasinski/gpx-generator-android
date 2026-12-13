package pl.example.gpxgenerator.offline.packs

import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.location.SearchResultAddress
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.network.RoadBounds
import java.io.File

class InstalledPackAreasTest {
    private val bounds = RoadBounds(54.0, 19.0, 55.0, 20.0)
    private val pack = RoadPackInfo(File("download-pl-x0796-y0576-s04.gpxroads"), "Drogi 54–55°N, 19–20°E", 3105140, bounds, "")
    private val towns = listOf(
        SearchResultAddress("Elbląg", GeoPoint(54.16, 19.4)),
        SearchResultAddress("Malbork", GeoPoint(54.04, 19.02))
    )

    @Test fun sharedFileAppearsOnlyUnderItsDominantProvince() {
        val regions = listOf("Pomorskie", "Warmińsko-mazurskie")
        val grouped = installedPackAreas(listOf(pack), mapOf(pack.catalogId to regions), towns, mapOf(pack.catalogId to "Warmińsko-mazurskie"))
        assertEquals(listOf("Warmińsko-mazurskie"), grouped.keys.toList())
        val rows = grouped.values.flatten()
        assertTrue(rows.all { it.label == "Elbląg i Malbork" && it.regions == regions })
        assertEquals(listOf(pack.file), rows.map { it.pack.file }.distinct())
    }

    @Test fun partialPackUsesOnlyPlacesWithinCoveredArea() {
        val partial = pack.copy(coveredBounds = listOf(RoadBounds(54.1, 19.3, 54.2, 19.5)))
        assertEquals("Elbląg", installedPackAreas(listOf(partial), emptyMap(), towns).values.single().single().label)
    }

    @Test fun subtilesUseTheirParentSelectionUntilAnExactCatalogEntryIsAvailable() {
        val child = pack.copy(file = File("download-pl-x0797-y0577-s01.gpxroads"))
        val groups = mapOf(pack.catalogId to listOf("Pomorskie"))
        assertEquals(setOf("Pomorskie"), installedPackAreas(listOf(child), groups, towns).keys)
        assertEquals(setOf("Warmińsko-mazurskie"), installedPackAreas(listOf(child),
            groups + (child.catalogId to listOf("Warmińsko-mazurskie")), towns).keys)
    }

    @Test fun olderNamedMapsKeepTheirOriginalNameOffline() {
        val old = pack.copy(file = File("beskidy.gpxroads"), name = "Beskidy")
        assertEquals("Beskidy", installedPackAreas(listOf(old), emptyMap(), emptyList()).getValue("Pozostałe mapy").single().label)
    }

    @Test fun sharedMarginDoesNotIntroduceAnUninstalledProvinceHeading() {
        val grouped = installedPackAreas(listOf(pack),
            mapOf(pack.catalogId to listOf("Mazowieckie", "Podlaskie")), towns,
            mapOf(pack.catalogId to "Podlaskie"), setOf("Mazowieckie"))
        assertEquals(setOf("Mazowieckie"), grouped.keys)
        assertEquals(listOf(pack), grouped.values.flatten().map { it.pack })
    }

    @Test fun partialRouteDownloadsAreSeparateFromCompleteRegions() {
        val extra = pack.copy(file = File("download-extra.gpxroads"))
        val grouped = installedPackAreas(listOf(pack, extra), mapOf(
            pack.catalogId to listOf("Małopolskie"), extra.catalogId to listOf("Lubuskie")), towns,
            mapOf(pack.catalogId to "Małopolskie", extra.catalogId to "Lubuskie"), setOf("Małopolskie"))
        assertEquals(setOf("Małopolskie", "Pozostałe mapy"), grouped.keys)
        assertEquals(listOf(extra), grouped.getValue("Pozostałe mapy").map { it.pack })
    }

    @Test fun onlyFullyInstalledRegionSelectionsCanBecomeHeadings() {
        val catalog = RoadPackCatalog(1, "release", emptyList(), listOf(
            RoadRegion("mazowieckie", "Mazowieckie", listOf(pack.catalogId)),
            RoadRegion("podlaskie", "Podlaskie", listOf(pack.catalogId, "missing")),
            RoadRegion("empty", "Pusty", emptyList())))
        assertEquals(setOf("Mazowieckie"), catalog.completeRegionNames(listOf(pack)))
        assertTrue(catalog.completeRegionNames(emptyList()).isEmpty())
    }

    @Test fun dominantProvinceStillWinsWhenBothSelectionsAreComplete() {
        val grouped = installedPackAreas(listOf(pack),
            mapOf(pack.catalogId to listOf("Pomorskie", "Warmińsko-mazurskie")), towns,
            mapOf(pack.catalogId to "Warmińsko-mazurskie"), setOf("Pomorskie", "Warmińsko-mazurskie"))
        assertEquals(setOf("Warmińsko-mazurskie"), grouped.keys)
        assertEquals(1, grouped.values.flatten().size)
    }
}
