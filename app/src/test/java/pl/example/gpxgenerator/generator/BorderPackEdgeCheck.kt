package pl.example.gpxgenerator.generator

import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.borders.CountryBoundaryReader
import pl.example.gpxgenerator.borders.SchengenBorderPolicy
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.model.OsmRoadGraph
import pl.example.gpxgenerator.model.RoutePreferences
import pl.example.gpxgenerator.network.RoadBounds
import pl.example.gpxgenerator.offline.packs.*
import java.io.File

/** Compare actual domestic routes in partial tiles to the complete, same-date release. */
class BorderPackEdgeCheck {
    private val reference = File(requireNotNull(System.getProperty("road.edge.reference")))
    private val candidate = File(requireNotNull(System.getProperty("road.production.root")))
    private fun catalog(root: File) = RoadPackCatalogCodec.parse(File(root, "catalog/regions.json").readText())
    private val poland = File(requireNotNull(System.getProperty("road.edge.poland"))).reader().use {
        requireNotNull(CountryBoundaryReader.read(it).countries.country("PL"))
    }

    private fun route(root: File, start: GeoPoint, end: GeoPoint): List<GeoPoint> {
        val query = RoadBounds.around(start, end)
        val domestic = SchengenBorderPolicy.create(start, false) { code ->
            require(code == "PL")
            poland
        }
        val selected = RoadPackSelector.select(query, catalog(root), emptySet(), borderPolicy = domestic)
        assertTrue("Missing coverage for $start to $end", selected.availableCoverage)
        if (root == candidate) assertTrue("Query must exercise partial coverage",
            selected.relevant.any { it.coveredBounds != listOf(it.bounds) })
        val roads = RoadPackReader.read(selected.relevant.map { File(root, it.path) }, query, domestic).roads
        val graph = OsmRoadGraph.buildOwned(roads, RoutePreferences(allowGravel = false),
            segmentAllowed = domestic.graphSegmentFilter(roads.nodes))
        val path = ViaRoutePlanner.findPath(graph, start, end, adaptStops = true).path
        domestic.validateRoute(path.pathPoints)
        assertTrue(path.pathPoints.size > 2)
        return path.pathPoints
    }

    private fun compare(start: GeoPoint, end: GeoPoint) {
        val points = route(reference, start, end)
        assertEquals(points, route(candidate, start, end))
        println("Identical domestic route $start to $end, ${points.size} GPX points")
    }

    @Test fun sokolkaKuznicaOnlyRequiresThePolishPartOfTheSearchBox() {
        val start = GeoPoint(53.402, 23.5)
        val query = RoadBounds.around(start, GeoPoint(53.511, 23.648))
        val catalog = catalog(candidate)
        val ids = catalog.packs.map { it.id }.toSet()
        assertFalse(RoadPackSelector.select(query, catalog, ids).availableCoverage)
        val files = File(requireNotNull(System.getProperty("road.edge.poland"))).parentFile
        for (schengen in listOf(false, true)) {
            val policy = SchengenBorderPolicy.create(start, schengen) { code ->
                if (code == "PL") poland else File(files, "${code.lowercase()}.boundaries.json").reader().use {
                    requireNotNull(CountryBoundaryReader.read(it).countries.country(code))
                }
            }
            val selection = RoadPackSelector.select(query, catalog, ids, borderPolicy = policy)
            assertTrue(selection.installedCoverage)
            assertTrue(selection.availableCoverage)
            val packs = selection.relevant.map { File(candidate, it.path) }
            assertTrue(RoadPackReader.read(packs, query, policy).roads.ways.isNotEmpty())
            // Remove the pack containing the Polish start. The same query must now fail.
            val remaining = selection.relevant.filter { pack -> pack.coveredBounds.none {
                start.latitude in it.minLat..it.maxLat && start.longitude in it.minLon..it.maxLon
            } }
            assertFalse(RoadPackReader.covers(query, remaining.flatMap { it.coveredBounds }, policy))
            assertThrows(MissingRoadPackCoverage::class.java) {
                RoadPackReader.read(remaining.map { File(candidate, it.path) }, query, policy)
            }
        }
    }

    @Test fun sokolkaKuznicaHasTheSameRoutingResultAsTheCompleteReference() {
        val start = GeoPoint(53.402, 23.5)
        val end = GeoPoint(53.511, 23.648)
        val expected = route(reference, start, end)
        assertEquals(418, expected.size)
        assertEquals(expected, route(candidate, start, end))
        println("Sokółka–Kuźnica: identical route, ${expected.size} GPX points")
    }

    @Test fun hajnowkaBialowieza() = compare(GeoPoint(52.737, 23.583), GeoPoint(52.702, 23.852))
    @Test fun fromborkBraniewo() = compare(GeoPoint(54.357, 19.679), GeoPoint(54.379, 19.820))
    @Test fun roadThroughKroscienko() = compare(
        GeoPoint(49.4726287, 22.6618554), GeoPoint(49.4605914, 22.6623276)) // OSM way 286420387.

    @Test fun ustrzykiKroscienkoAgreesWhenTheSideRoadNetworkIsDisconnected() {
        for (root in listOf(reference, candidate)) {
            val error = assertThrows(java.io.IOException::class.java) {
                route(root, GeoPoint(49.431, 22.58), GeoPoint(49.469, 22.663))
            }
            assertTrue(error.message.orEmpty().contains("Brak połączenia"))
        }
    }
}
