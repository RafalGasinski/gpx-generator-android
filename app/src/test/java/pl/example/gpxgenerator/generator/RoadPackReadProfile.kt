package pl.example.gpxgenerator.generator

import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.model.*
import pl.example.gpxgenerator.network.RoadBounds
import pl.example.gpxgenerator.offline.packs.*
import java.io.File

/** Opt-in comparison of local packs. No downloads, emulator, or explicit GC. */
class RoadPackReadProfile {
    private val start = GeoPoint(49.9961,20.0358)
    private val end = GeoPoint(49.6892,19.2058)
    @Test fun comparesProductionAndLegacyPack() {
        val root = File(requireNotNull(System.getProperty("road.read.root")))
        val releaseDir = File(requireNotNull(System.getProperty("road.production.root")))
        val catalog = RoadPackCatalogCodec.parse(File(releaseDir,"catalog/regions.json").readText())
        val files = catalog.packs.map { File(releaseDir,it.path) }
        val installed = catalog.packs.map { pack -> RoadPackInfo(File(releaseDir,pack.path),
            pack.name,pack.sizeBytes,pack.bounds,"profile",pack.coveredBounds) }
        val production = profile("production-selected",RoadPackReader.selectFilesForBounds(installed,RoadBounds.around(start,end)))
        assertTrue("Installed-file selection changed GPX geometry",production==profile("production-all-installed",files))
        assertTrue("Production and legacy GPX geometry differ",production==profile("beskidy",listOf(File(root,"beskidy-test.gpxroads"))))
    }
    private fun profile(label: String, files: List<File>): List<GeoPoint> {
        val data = RoadPackReader.read(files,RoadBounds.around(start,end))
        println("READ $label: installed=${files.size}, selected=${data.stats.files}, tiles=${data.stats.tiles}, " +
            "compressed=${data.stats.compressedBytes}, decoded=${data.stats.decodedBytes}, elapsed=${data.stats.elapsedMs} ms; " +
            "nodes=${data.stats.nodes}, ways=${data.stats.ways}; manifest=${data.stats.manifestMs} ms, decode=${data.stats.tileReadMs} ms, merge=${data.stats.mergeMs} ms, duplicates=${data.stats.skippedDuplicateTiles}; " +
            "nodeChecks=${data.stats.mergedNodeChecks}, skippedRefs=${data.stats.skippedNodeReferences}, reusedWays=${data.stats.reusedWays}")
        val graphStarted = System.nanoTime()
        val graph = OsmRoadGraph.buildOwned(data.roads,RoutePreferences())
        val graphMs = (System.nanoTime() - graphStarted) / 1e6
        val result = RoadRoutePlanner.findPath(graph,start,end)
        println("ROUTE $label: graph=${graphMs} ms, snap=${result.snapTimeMs} ms, A*=${result.aStarTimeMs} ms")
        assertEquals(4428,result.path.pathPoints.size)
        assertEquals(100.58715812394955,result.path.totalDistanceKm,1e-8)
        return result.path.pathPoints
    }
}
