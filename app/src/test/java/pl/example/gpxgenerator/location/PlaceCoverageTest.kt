package pl.example.gpxgenerator.location

import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.network.RoadBounds

class PlaceCoverageTest {
    private val coverage = PlaceCoverage(listOf(RoadBounds(48.0, 12.0, 56.0, 26.0)))

    @Test fun excludesUnsupportedCountriesAndDistantMatchesEvenWhenTheProviderIgnoresBounds() {
        assertTrue(coverage.accepts("pl", GeoPoint(49.88, 19.49)))
        assertFalse(coverage.accepts("BY", GeoPoint(53.68, 23.83)))
        assertFalse(coverage.accepts("SE", GeoPoint(67.85, 20.23)))
        assertFalse(coverage.accepts("CN", GeoPoint(39.90, 116.41)))
        assertFalse(coverage.accepts("DE", GeoPoint(53.55, 9.99)))
        assertFalse(coverage.accepts(null, GeoPoint(49.88, 19.49)))
        val gap = PlaceCoverage(listOf(RoadBounds(49.0, 18.0, 50.0, 19.0), RoadBounds(49.0, 20.0, 50.0, 21.0)))
        assertFalse(gap.accepts("PL", GeoPoint(49.5, 19.5)))
    }

    @Test fun accentInsensitiveNamesAndDuplicateProviderResults() {
        assertEquals("lodz", placeNameKey(" Łódź "))
        val town = SearchResultAddress("Wadowice, PL", GeoPoint(49.88, 19.49))
        val native = SearchResultAddress("34-100 Wadowice, Poland", GeoPoint(49.881, 19.489))
        val elsewhere = town.copy(point = GeoPoint(52.1, 21.0))
        assertEquals(listOf(town, elsewhere), mergePlaceResults(listOf(town), listOf(native, elsewhere)))
    }
}
