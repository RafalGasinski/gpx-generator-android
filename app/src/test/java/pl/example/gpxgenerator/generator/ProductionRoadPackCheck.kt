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
        fun routeFromPacks(filtered: Boolean): RoadRouteResult {
            val preferences = RoutePreferences(allowGravel = false)
            val data = RoadPackReader.read(files, query, null,
                preferences = if (filtered) preferences else null)
            println("Early filter=$filtered: ${data.stats.nodes} nodes, ${data.stats.ways} ways")
            val graph = OsmRoadGraph.buildOwned(data.roads, preferences)
            return RoadRoutePlanner.findPath(graph, start, end)
        }
        val route = routeFromPacks(false)
        val optimized = routeFromPacks(true)
        assertEquals(route.path.pathPoints, optimized.path.pathPoints)
        assertEquals(route.path.totalDistanceKm, optimized.path.totalDistanceKm, 0.0)
        assertTrue(route.path.pathPoints.size>2)
        assertTrue(route.path.totalDistanceKm>start.distanceTo(end))
        assertTrue(route.path.totalDistanceKm<200)
        assertTrue(route.startSnapDistanceKm<=.2 && route.endSnapDistanceKm<=.2)
        println("Verified ${catalog.packs.size} files, ${catalog.regions.size} regions; route uses ${files.size} files, GPX ${route.path.pathPoints.size} points, ${route.path.totalDistanceKm} km")
    }
    @Test fun independentlyLoadedProductionLegsKeepAContinuousTrackAtVia() {
        val root = File(requireNotNull(System.getProperty("road.production.root")))
        val catalog = RoadPackCatalogCodec.parse(File(root, "catalog/regions.json").readText())
        val preferences = RoutePreferences(allowGravel = false)
        val start = GeoPoint(49.9961, 20.0358)
        val end = GeoPoint(49.6892, 19.2058)
        fun leg(from: GeoPoint, to: GeoPoint, anchor: RoadAnchor?): RouteCandidate {
            val query = RoadBounds.around(from, to)
            val installed = catalog.packs.map { it.id }.toSet()
            val selection = RoadPackSelector.select(query, catalog, installed)
            assertTrue(selection.installedCoverage)
            val files = selection.relevant.map { File(root, it.path) }
            val data = RoadPackReader.read(files, query, null, preferences = preferences)
            val graph = OsmRoadGraph.buildOwned(data.roads, preferences)
            val route = ViaRoutePlanner.findPath(graph, from, to, adaptStops = true, startAnchor = anchor)
            return RouteCandidate(route.path.pathPoints.first(), route.path.pathPoints.last(),
                route.path.pathPoints, preferences, route.path.totalDistanceKm, route.path.pathPoints.size,
                startSnapDistanceKm = route.startSnapDistanceKm, endSnapDistanceKm = route.endSnapDistanceKm,
                endAnchor = route.endAnchor, offlineDiagnostics = data.stats)
        }
        val baseline = leg(start, end, null)
        val via = baseline.roadPoints[baseline.roadPoints.size / 2]
        val staged = StagedRoutePlanner.generate(start, end, listOf(via), preferences) { from, to, anchor, _ ->
            leg(from, to, anchor)
        }
        assertEquals(2, staged.stages.size)
        assertEquals(staged.stages[0].end, staged.stages[1].start)
        assertEquals(listOf(staged.stages[0].end), staged.viaPoints)
        assertTrue(staged.startSnapDistanceKm <= .2 && staged.endSnapDistanceKm <= .2)
        assertTrue(staged.estimatedDistanceKm in 50.0..200.0)
        println("Staged production route: ${staged.roadPoints.size} points, ${staged.estimatedDistanceKm} km; " +
            "nodes per leg: ${staged.stages.map { it.offlineDiagnostics!!.nodes }}")
        val kielce = GeoPoint(50.8661, 20.6286)
        val radom = GeoPoint(51.4027, 21.1471)
        val longer = StagedRoutePlanner.generate(start, radom, listOf(kielce), preferences) { from, to, anchor, _ ->
            leg(from, to, anchor)
        }
        assertEquals(2, longer.stages.size)
        assertEquals(longer.stages[0].end, longer.stages[1].start)
        assertTrue(longer.estimatedDistanceKm in 150.0..500.0)
        println("Krakow-Kielce-Radom staged: ${longer.estimatedDistanceKm} km; " +
            "nodes per leg: ${longer.stages.map { it.offlineDiagnostics!!.nodes }}")
    }

}
