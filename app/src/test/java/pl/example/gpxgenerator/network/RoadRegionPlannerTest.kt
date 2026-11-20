package pl.example.gpxgenerator.network

import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class RoadRegionPlannerTest {
    @Test
    fun `small request stays a single query`() {
        val bounds = RoadBounds(50.0, 20.0, 50.1, 20.1)
        assertEquals(listOf(bounds), RoadRegionPlanner.plan(bounds))
    }

    @Test
    fun `large request is bounded with no gaps or overlap of interiors`() {
        val bounds = RoadBounds(50.0, 20.0, 50.5, 21.0)
        val parts = RoadRegionPlanner.plan(bounds)
        assertEquals(4, parts.size)
        assertEquals(parts, RoadRegionPlanner.plan(bounds))
        assertEquals(bounds.minLat, parts.minOf { it.minLat }, 0.0)
        assertEquals(bounds.maxLat, parts.maxOf { it.maxLat }, 0.0)
        assertEquals(bounds.minLon, parts.minOf { it.minLon }, 0.0)
        assertEquals(bounds.maxLon, parts.maxOf { it.maxLon }, 0.0)
        // Angular area is exact here; using the approximate km² areas would introduce cosine rounding.
        assertEquals((bounds.maxLat - bounds.minLat) * (bounds.maxLon - bounds.minLon),
            parts.sumOf { (it.maxLat - it.minLat) * (it.maxLon - it.minLon) }, 1e-12)
        for ((index, part) in parts.withIndex()) {
            assertTrue(bounds.contains(part))
            assertTrue(part.approximateAreaKm2 <= RoadRegionPlanner.MAX_PART_AREA_KM2)
            for (other in parts.drop(index + 1)) {
                val overlapLat = minOf(part.maxLat, other.maxLat) - maxOf(part.minLat, other.minLat)
                val overlapLon = minOf(part.maxLon, other.maxLon) - maxOf(part.minLon, other.minLon)
                assertFalse(overlapLat > 0 && overlapLon > 0)
            }
        }
    }

    @Test
    fun `negative coordinates preserve full coverage`() {
        val bounds = RoadBounds(-40.5, -70.0, -40.0, -69.0)
        val parts = RoadRegionPlanner.plan(bounds)
        assertTrue(parts.size > 1)
        assertTrue(parts.all { bounds.contains(it) && it.approximateAreaKm2 <= 1000 })
        assertEquals(0.5, parts.sumOf { (it.maxLat - it.minLat) * (it.maxLon - it.minLon) }, 1e-12)
    }

    @Test
    fun `invalid and excessive requests are rejected before network work`() {
        for (bounds in listOf(RoadBounds(51.0, 20.0, 50.0, 21.0),
            RoadBounds(Double.NaN, 20.0, 51.0, 21.0), RoadBounds(-80.0, -170.0, 80.0, 170.0))) {
            assertThrows(IOException::class.java) { RoadRegionPlanner.plan(bounds) }
        }
    }
}
