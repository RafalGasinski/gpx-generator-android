package pl.example.gpxgenerator.offline.packs

import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.network.RoadBounds
import java.io.File

class RoadPackUpdatesTest {
    private fun pack(id: String, bounds: RoadBounds) =
        RemoteRoadPack(id, id, "releases/pl-2026-11-30-r01/$id.gpxroads", 10, "a".repeat(64), bounds, 3)
    private val west = pack("west", RoadBounds(50.0, 20.0, 50.5, 20.5))
    private val east = pack("east", RoadBounds(50.0, 20.5, 50.5, 21.0))
    private val distant = pack("distant", RoadBounds(52.0, 22.0, 52.5, 22.5))
    private val catalog = RoadPackCatalog(1, "pl-2026-11-30-r01", listOf(west, east, distant), emptyList())
    private fun old(id: String, bounds: RoadBounds) =
        RoadPackInfo(File("download-$id.gpxroads"), id, 100, bounds, "")

    @Test fun changingTheGridPreservesInstalledCoverageAndIncludesRequestedRegions() {
        val installed = listOf(old("parent", RoadBounds(50.0, 20.0, 50.5, 21.0)))
        assertEquals(listOf(west, east), catalog.updatePacks(installed, emptyList()))
        assertEquals(listOf(west, east, distant), catalog.updatePacks(installed, listOf(distant)))
    }

    @Test fun touchingTilesDoNotExpandAnUpdateAndPartialCoverageIsRespected() {
        val installed = listOf(old("parent", RoadBounds(50.0, 20.0, 50.5, 21.0))
            .copy(coveredBounds = listOf(west.bounds)))
        assertEquals(listOf(west), catalog.updatePacks(installed, emptyList()))
        assertEquals(listOf(distant), catalog.updatePacks(emptyList(), listOf(distant)))
    }

    @Test fun updatesDetectChangedFilesRemovedIdsAndAnotherRelease() {
        val installed = listOf(old("west", west.bounds))
        assertFalse(catalog.hasUpdates(emptyList(), emptySet(), null))
        assertFalse(catalog.hasUpdates(installed, setOf("west"), catalog.release))
        assertFalse(catalog.hasUpdates(installed, setOf("west"), null))
        assertTrue(catalog.hasUpdates(installed, emptySet(), catalog.release))
        assertTrue(catalog.hasUpdates(installed, setOf("west"), "pl-2026-12-01"))
        assertTrue(catalog.hasUpdates(listOf(old("obsolete", west.bounds)), emptySet(), null))
    }

    @Test fun unchangedPackDoesNotPullInOverlappingCatalogFiles() {
        val overlap = pack("overlap", RoadBounds(50.0, 20.25, 50.5, 20.75))
        val shared = catalog.copy(packs = catalog.packs + overlap)
        assertEquals(listOf(west), shared.updatePacks(listOf(old("west", west.bounds)), emptyList()))
        assertEquals(listOf(west, distant), shared.updatePacks(listOf(old("west", west.bounds)), listOf(distant)))
    }

    @Test fun changedCoverageForAnExistingIdStillUsesGeographicMigration() {
        assertEquals(listOf(west, east), catalog.updatePacks(
            listOf(old("west", RoadBounds(50.0, 20.0, 50.5, 21.0))), emptyList()))
    }
}
