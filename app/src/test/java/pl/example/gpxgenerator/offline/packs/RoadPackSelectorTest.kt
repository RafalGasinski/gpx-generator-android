package pl.example.gpxgenerator.offline.packs

import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.borders.*
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.network.RoadBounds
import pl.example.gpxgenerator.generator.LoopRoutePlanner

class RoadPackSelectorTest {
    private fun pack(id: String, west: Double, east: Double) = RemoteRoadPack(id,id,
        "releases/test/$id.gpxroads",100,"0".repeat(64),RoadBounds(49.0,west,51.0,east),2)
    private val west = pack("west",19.0,20.0)
    private val east = pack("east",20.0,21.0)
    private val extra = pack("extra",21.0,22.0)
    private fun catalog(vararg packs: RemoteRoadPack) = RoadPackCatalog(1,"test",packs.toList(),
        listOf(RoadRegion("a","A",packs.map { it.id }),RoadRegion("b","B",packs.map { it.id })))

    @Test fun `only the enabled countries require data or downloads`() {
        val query = RoadBounds(49.5, 19.5, 50.5, 21.5)
        fun policy(crossings: Boolean) = SchengenBorderPolicy.create(GeoPoint(50.0, 19.7), crossings) { code ->
            val w = when (code) { "PL" -> 19.0; "DE" -> 20.0; else -> 30.0 }
            val ring = BoundaryRing(doubleArrayOf(w,49.0,w+1,49.0,w+1,51.0,w,51.0,w,49.0))
            CountryBoundary(code, code, listOf(BoundaryPolygon(ring)))
        }
        val domestic = RoadPackSelector.select(query, catalog(west,east,extra), setOf(west.id), borderPolicy = policy(false))
        assertTrue(domestic.installedCoverage)
        assertTrue(domestic.missing.isEmpty())
        val crossings = policy(true)
        val international = RoadPackSelector.select(query, catalog(west,east,extra), setOf(west.id), borderPolicy = crossings)
        assertTrue(international.availableCoverage)
        assertEquals(listOf(east), international.missing)
        assertFalse(RoadPackSelector.select(query, catalog(west), setOf(west.id), borderPolicy = crossings).availableCoverage)
    }

    @Test fun `cross boundary selects only overlapping files and deduplicates shared region refs`() {
        val selected = RoadPackSelector.select(RoadBounds(49.5,19.5,50.5,20.5),catalog(west,east,extra),emptySet())
        assertEquals(listOf("west","east"),selected.missing.map { it.id })
        assertEquals(200,selected.downloadBytes)
        assertTrue(selected.availableCoverage)
        assertFalse(selected.installedCoverage)
    }

    @Test fun `matching installed file is not downloaded twice`() {
        val selected = RoadPackSelector.select(RoadBounds(49.5,19.5,50.5,20.5),catalog(west,east),setOf("west"))
        assertEquals(listOf("east"),selected.missing.map { it.id })
        assertEquals(100,selected.downloadBytes)
    }

    @Test fun `touching a boundary does not require the next cell`() {
        val selected = RoadPackSelector.select(RoadBounds(49.5,19.5,50.5,20.0),catalog(west,east),emptySet())
        assertEquals(listOf("west"),selected.missing.map { it.id })
        assertTrue(selected.availableCoverage)
    }

    @Test fun `outer bbox cannot hide missing middle region`() {
        val selected = RoadPackSelector.select(RoadBounds(49.5,19.5,50.5,21.5),catalog(west,extra),emptySet())
        assertFalse(selected.availableCoverage)
        assertFalse(selected.installedCoverage)
    }

    @Test fun `legacy installed pack covering route avoids unnecessary downloads`() {
        val selected = RoadPackSelector.select(RoadBounds(49.5,19.5,50.5,20.5),catalog(west,east),emptySet(),
            listOf(RoadBounds(49.0,19.0,51.0,21.0)))
        assertTrue(selected.installedCoverage)
        assertTrue(selected.missing.isEmpty())
    }

    @Test fun `installed bounds outside catalog can complete coverage but do not hide real gaps`() {
        val query=RoadBounds(49.5,19.5,50.5,21.5)
        val selected = RoadPackSelector.select(query,catalog(west,east),emptySet(),listOf(extra.bounds))
        assertTrue(selected.availableCoverage)
        assertEquals(listOf("west","east"),selected.missing.map { it.id })
        val gapped = RoadPackSelector.select(query,catalog(west),emptySet(),listOf(extra.bounds))
        assertFalse(gapped.availableCoverage)
    }

    @Test fun `via envelope and entire loop envelope select beyond endpoints`() {
        val start=GeoPoint(50.0,19.2)
        val end=GeoPoint(50.0,19.3)
        val via=GeoPoint(50.0,20.5)
        val route=RoadBounds.around(listOf(start,via,end))
        assertEquals(setOf("west","east"),RoadPackSelector.select(route,catalog(west,east,extra),emptySet()).missing.map { it.id }.toSet())
        val plan=LoopRoutePlanner.plan(GeoPoint(50.0,19.9),100.0,90.0)
        val expected=listOf(west,east,extra).filter { it.bounds.minLon<plan.bounds.maxLon && it.bounds.maxLon>plan.bounds.minLon }
        assertEquals(expected,RoadPackSelector.select(plan.bounds,catalog(west,east,extra),emptySet()).relevant)
    }

    @Test fun `invalid zero or nonfinite envelope is rejected`() {
        for (bounds in listOf(RoadBounds(50.0,20.0,50.0,21.0),RoadBounds(Double.NaN,20.0,51.0,21.0))) {
            assertThrows(IllegalArgumentException::class.java) { RoadPackSelector.select(bounds,catalog(west),emptySet()) }
        }
    }

    @Test fun stageAreasShareFilesWithoutRequestingDataBetweenThem() {
        val a = RoadBounds(49.5, 19.2, 50.5, 19.9)
        val b = RoadBounds(49.5, 21.1, 50.5, 21.9)
        val selection = RoadPackSelector.selectAreas(listOf(a, a, b), catalog(west, east, extra),
            emptySet(), emptyList(), null)
        assertEquals(listOf(west, extra), selection.missing)
        assertEquals(200, selection.downloadBytes)
        assertTrue(selection.availableCoverage)
        assertFalse(selection.installedCoverage)
        val missing = RoadPackSelector.selectAreas(listOf(a, b), catalog(west), setOf(west.id), emptyList(), null)
        assertFalse(missing.availableCoverage)
    }
}
