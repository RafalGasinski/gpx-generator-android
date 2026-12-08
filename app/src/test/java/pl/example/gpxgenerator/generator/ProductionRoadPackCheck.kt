package pl.example.gpxgenerator.generator

import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.model.*
import pl.example.gpxgenerator.network.RoadBounds
import pl.example.gpxgenerator.offline.packs.*
import java.io.File

/** Opt-in verification of built production artifacts, no network or emulator. */
class ProductionRoadPackCheck {
    @Test fun readerAndSelectorRejectAQueryThatStraddlesTheEdgeOfTheRelease() {
        val root = File(requireNotNull(System.getProperty("road.production.root")))
        val catalog = RoadPackCatalogCodec.parse(File(root, "catalog/regions.json").readText())
        val rectangles = catalog.packs.map { it.bounds }
        val probe = rectangles.asSequence().map { bounds ->
            val middle = (bounds.minLat + bounds.maxLat) / 2
            RoadBounds(middle - 0.001, bounds.maxLon - 0.001, middle + 0.001, bounds.maxLon + 0.001)
        }.first { !RoadPackReader.covers(it, rectangles) }
        val selection = RoadPackSelector.select(probe, catalog, emptySet())
        assertTrue(selection.relevant.isNotEmpty())
        assertFalse(selection.availableCoverage)
        val error = assertThrows(java.io.IOException::class.java) {
            RoadPackReader.read(selection.relevant.map { File(root, it.path) }, probe)
        }
        assertTrue(error.message.orEmpty().contains("nie obejmują całego obszaru"))
    }

    @Test fun verifiesPublishedFilesAndCrossCellRoute() {
        val root = File(requireNotNull(System.getProperty("road.production.root")))
        val catalog = RoadPackCatalogCodec.parse(File(root,"catalog/regions.json").readText())
        assertEquals(16,catalog.regions.size)
        catalog.packs.forEach { pack ->
            File(root,pack.path).also { file ->
                assertEquals(pack.sizeBytes,file.length())
                assertEquals(pack.sha256,sha256(file))
                val meta = RoadPackReader.inspect(file,verifyContent = true)
                assertEquals(pack.bounds,meta.bounds)
                assertEquals(pack.name,meta.name)
                assertEquals(pack.formatVersion, meta.version)
                assertEquals(pack.coveredBounds, meta.coveredBounds)
            }
        }
        val start = GeoPoint(49.9961,20.0358)
        val end = GeoPoint(49.6892,19.2058)
        val query = RoadBounds.around(start,end)
        val provinces = catalog.regions.filter { it.id in setOf("malopolskie", "slaskie") }
        assertEquals(2, provinces.size)
        val installed = provinces.flatMap { it.packIds }.toSet()
        val selection = RoadPackSelector.select(query, catalog, installed)
        assertTrue(selection.installedCoverage)
        assertTrue(selection.missing.isEmpty())
        val files = selection.relevant.filter { it.id in installed }.map { File(root, it.path) }
        val data = RoadPackReader.read(files,query)
        val graph = OsmRoadGraph.buildOwned(data.roads,RoutePreferences(allowGravel=false))
        val route = RoadRoutePlanner.findPath(graph,start,end)
        assertTrue(route.path.pathPoints.size>2)
        assertTrue(route.path.totalDistanceKm>start.distanceTo(end))
        assertTrue(route.path.totalDistanceKm<200)
        assertTrue(route.startSnapDistanceKm<=.2 && route.endSnapDistanceKm<=.2)
        println("Verified ${catalog.packs.size} files, ${catalog.regions.size} regions; route uses ${files.size} files, GPX ${route.path.pathPoints.size} points, ${route.path.totalDistanceKm} km")
    }
}
