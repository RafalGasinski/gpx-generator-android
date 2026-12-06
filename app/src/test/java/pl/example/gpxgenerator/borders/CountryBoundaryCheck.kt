package pl.example.gpxgenerator.borders

import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.generator.RoadRoutePlanner
import pl.example.gpxgenerator.model.OsmRoadGraph
import pl.example.gpxgenerator.model.RoutePreferences
import pl.example.gpxgenerator.network.RoadBounds
import pl.example.gpxgenerator.offline.packs.RoadPackCatalogCodec
import pl.example.gpxgenerator.offline.packs.RoadPackReader
import java.io.File
import java.time.Instant

/** Opt-in real data validation; never downloads or changes the route graph. */
class CountryBoundaryCheck {
    @Test fun readsRealGeometryAndClassifiesReferenceRoute() {
        val file = File(requireNotNull(System.getProperty("border.check.file")))
        val startRead = System.nanoTime()
        val dataset = file.reader(Charsets.UTF_8).use(CountryBoundaryReader::read)
        val readMs = (System.nanoTime() - startRead) / 1e6
        assertEquals(Instant.parse("2026-11-30T21:26:17Z"), dataset.snapshot)
        val countries = dataset.countries
        for (point in listOf(GeoPoint(52.2297,21.0122), GeoPoint(50.0614,19.9366), GeoPoint(54.3520,18.6466))) {
            assertEquals("PL", countries.locate(point).unambiguousInterior)
        }
        for (point in listOf(GeoPoint(50.0755,14.4378), GeoPoint(49.2231,18.7394), GeoPoint(52.5200,13.4050))) {
            assertNull(countries.locate(point).unambiguousInterior)
        }
        val root = File(requireNotNull(System.getProperty("border.check.packs")))
        val catalog = RoadPackCatalogCodec.parse(File(root,"catalog/regions.json").readText())
        val start = GeoPoint(49.9961,20.0358)
        val end = GeoPoint(49.6892,19.2058)
        val roads = RoadPackReader.read(catalog.packs.map { File(root,it.path) },RoadBounds.around(start,end))
        val domestic = SchengenBorderPolicy.create(start, false) { code -> requireNotNull(countries.country(code)) }
        val graphStarted = System.nanoTime()
        val segmentFilter = domestic.graphSegmentFilter(roads.roads.nodes)
        val graph = OsmRoadGraph.buildOwned(roads.roads,RoutePreferences(allowGravel=false), segmentAllowed=segmentFilter)
        val graphMs = (System.nanoTime() - graphStarted) / 1e6
        println("Domestic graph with borders: ${graphMs} ms; whole area inside=${segmentFilter==null}")
        val result = RoadRoutePlanner.findPath(graph,start,end)
        val points = result.path.pathPoints
        assertEquals(4428,points.size)
        assertEquals(100.58715812394955,result.path.totalDistanceKm,1e-8)
        val classifyStart = System.nanoTime()
        var touches = 0
        for (i in 1 until points.size) {
            when (countries.segment("PL",points[i-1],points[i])) {
                SegmentCountryRelation.INSIDE -> Unit
                SegmentCountryRelation.TOUCHES_BOUNDARY -> touches++
                else -> fail("Reference route unexpectedly leaves Poland at point $i")
            }
        }
        val classifyMs = (System.nanoTime() - classifyStart) / 1e6
        assertEquals(SegmentCountryRelation.OUTSIDE,countries.segment("PL",end,GeoPoint(49.2231,18.7394)))
        println("Border check: file=${file.length()} B, read=${readMs} ms; ${points.size-1} segments=${classifyMs} ms, touches=$touches; JVM heap limit=${Runtime.getRuntime().maxMemory() / 1048576} MiB (not an Android RAM measurement)")
    }
    private fun loadCountry(code: String): CountryBoundary {
        val root = File(requireNotNull(System.getProperty("border.check.assets")))
        val file = File(root,"${code.lowercase()}.boundaries.json")
        val manifest = com.google.gson.JsonParser.parseString(File(root,"manifest.json").readText()).asJsonObject
        val metadata = manifest.getAsJsonArray("countries").first { it.asJsonObject.get("code").asString == code }.asJsonObject
        assertEquals(metadata.get("sha256").asString,pl.example.gpxgenerator.offline.packs.sha256(file))
        assertEquals(metadata.get("sizeBytes").asLong,file.length())
        val dataset = file.reader().use(CountryBoundaryReader::read)
        assertEquals(Instant.parse("2026-11-30T21:26:17Z"),dataset.snapshot)
        return requireNotNull(dataset.countries.country(code))
    }

    @Test fun schengenPermitsActualPolishSlovakRoadConnection() {
        verifyCrossing(RoadBounds(49.4,18.7,49.65,19.1),"SK")
    }

    @Test fun schengenPermitsActualPolishGermanRoadConnection() {
        verifyCrossing(RoadBounds(51.05,14.95,51.25,15.1),"DE")
    }

    @Test fun schengenPermitsActualPolishCzechRoadConnection() {
        verifyCrossing(RoadBounds(49.65,18.45,49.8,18.75),"CZ")
    }

    @Test fun schengenPermitsActualPolishLithuanianRoadConnection() {
        verifyCrossing(RoadBounds(54.0,23.1,54.45,23.7),"LT")
    }

    private fun verifyCrossing(bounds: RoadBounds, neighbour: String) {
        val countries = SchengenBorderPolicy.SUPPORTED_COUNTRIES.associateWith(::loadCountry)
        val start = GeoPoint(50.0614,19.9366)
        val domestic = SchengenBorderPolicy.create(start,false,countries::getValue)
        val schengen = SchengenBorderPolicy.create(start,true,countries::getValue)
        // Non-Schengen neighbours remain outside even when enabled.
        for (point in listOf(GeoPoint(49.8397,24.0297),GeoPoint(53.9006,27.5590),GeoPoint(54.7104,20.4522))) {
            assertThrows(java.io.IOException::class.java) { schengen.validateStop(point,"Meta") }
        }
        val root = File(requireNotNull(System.getProperty("border.check.packs")))
        val catalog = RoadPackCatalogCodec.parse(File(root,"catalog/regions.json").readText())
        val data = RoadPackReader.read(catalog.packs.map { File(root,it.path) },bounds).roads
        val graph = OsmRoadGraph.build(data,RoutePreferences(),schengen.graphSegmentFilter(data.nodes))
        val crossing = graph.adjacency.values.asSequence().flatten().firstOrNull { edge ->
            countries.getValue("PL").locate(graph.nodes.getValue(edge.fromNodeId)) == PointCountryRelation.INSIDE &&
                countries.getValue(neighbour).locate(graph.nodes.getValue(edge.toNodeId)) == PointCountryRelation.INSIDE
        }
        assertNotNull("No actual routable PL-$neighbour crossing edge in fixture",crossing)
        val edge = requireNotNull(crossing)
        val from = graph.nodes.getValue(edge.fromNodeId)
        val to = graph.nodes.getValue(edge.toNodeId)
        val route = pl.example.gpxgenerator.generator.ViaRoutePlanner.findPath(graph,from,to,adaptStops=true)
        schengen.validateRoute(route.path.pathPoints)
        assertThrows(java.io.IOException::class.java) { domestic.validateStop(to,"Meta") }
        val restricted = OsmRoadGraph.build(data,RoutePreferences(),domestic.graphSegmentFilter(data.nodes))
        assertFalse(restricted.adjacency[edge.fromNodeId].orEmpty().any { it.toNodeId == edge.toNodeId })
        println("Verified real PL-$neighbour crossing: $from -> $to, ${route.path.totalDistanceKm} km")
    }

}
