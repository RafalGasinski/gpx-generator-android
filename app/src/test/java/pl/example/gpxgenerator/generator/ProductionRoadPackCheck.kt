package pl.example.gpxgenerator.generator

import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.model.*
import pl.example.gpxgenerator.network.RoadBounds
import pl.example.gpxgenerator.offline.packs.*
import java.io.File

/** Opt-in verification of built production artifacts, no network or emulator. */
class ProductionRoadPackCheck {
    @Test fun verifiesPublishedFilesAndCrossCellRoute() {
        val root = File(requireNotNull(System.getProperty("road.production.root")))
        val catalog = RoadPackCatalogCodec.parse(File(root,"catalog/regions.json").readText())
        assertEquals(16,catalog.regions.size)
        val files = catalog.packs.map { pack ->
            File(root,pack.path).also { file ->
                assertEquals(pack.sizeBytes,file.length())
                assertEquals(pack.sha256,sha256(file))
                val meta = RoadPackReader.inspect(file,verifyContent = true)
                assertEquals(pack.bounds,meta.bounds)
                assertEquals(pack.name,meta.name)
                assertEquals(2,meta.version)
            }
        }
        val start = GeoPoint(49.9961,20.0358)
        val end = GeoPoint(49.6892,19.2058)
        val data = RoadPackReader.read(files,RoadBounds.around(start,end))
        val graph = OsmRoadGraph.buildOwned(data.roads,RoutePreferences(allowGravel=false))
        val route = RoadRoutePlanner.findPath(graph,start,end)
        assertTrue(route.path.pathPoints.size>2)
        assertTrue(route.path.totalDistanceKm>start.distanceTo(end))
        assertTrue(route.path.totalDistanceKm<200)
        assertTrue(route.startSnapDistanceKm<=.2 && route.endSnapDistanceKm<=.2)
        println("Production: ${files.size} files, ${catalog.regions.size} regions; GPX ${route.path.pathPoints.size} points, ${route.path.totalDistanceKm} km")
    }
}
