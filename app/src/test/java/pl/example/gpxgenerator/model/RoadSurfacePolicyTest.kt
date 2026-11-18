package pl.example.gpxgenerator.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.example.gpxgenerator.generator.AStarRouter
import pl.example.gpxgenerator.network.OsmWay
import pl.example.gpxgenerator.network.WayDirection
import pl.example.gpxgenerator.network.OverpassResponseData

class RoadSurfacePolicyTest {
    private val nodes = mapOf(
        1L to GeoPoint(50.0, 20.0),
        2L to GeoPoint(50.001, 20.01),
        3L to GeoPoint(50.0, 20.02)
    )
    private val roadTypes = listOf(
        "primary", "primary_link", "secondary", "secondary_link", "tertiary", "tertiary_link",
        "unclassified", "residential", "living_street", "track", "service"
    )
    private val unpavedSurfaces = listOf(
        "unpaved", "gravel", "fine_gravel", "compacted", "dirt", "earth", "ground", "grass",
        "sand", "mud", "pebblestone", "woodchips"
    )

    @Test
    fun `known unpaved surfaces are excluded for every road class when gravel is disabled`() {
        for (road in roadTypes) for (surface in unpavedSurfaces) {
            val graph = graph(way(road, surface), allowGravel = false)
            assertTrue("$road / $surface must be excluded", graph.adjacency.isEmpty())
        }
    }

    @Test
    fun `gravel option admits unpaved roads across road classes`() {
        for (road in roadTypes) for (surface in unpavedSurfaces) {
            assertNotNull("$road / $surface", AStarRouter.findPath(
                graph(way(road, surface), allowGravel = true), 1, 3
            ))
        }
    }

    @Test
    fun `paved roads including tracks remain available with gravel disabled`() {
        for (road in roadTypes) for (surface in listOf("asphalt", "paved", "concrete", "paving_stones")) {
            assertNotNull("$road / $surface", AStarRouter.findPath(
                graph(way(road, surface), allowGravel = false), 1, 3
            ))
        }
    }

    @Test
    fun `missing or unrecognised surface does not automatically exclude a road`() {
        for (road in roadTypes) for (surface in listOf(null, "", "unknown")) {
            assertNotNull("$road / $surface", AStarRouter.findPath(
                graph(way(road, surface), allowGravel = false), 1, 3
            ))
        }
    }

    @Test
    fun `motorways expressways and their links are always excluded`() {
        for (road in listOf("motorway", "motorway_link", "trunk", "trunk_link")) {
            for (allowGravel in listOf(false, true)) for (avoidHighways in listOf(false, true)) {
                val graph = graph(way(road, "asphalt"), allowGravel, avoidHighways)
                assertTrue("$road must never enter the graph", graph.adjacency.isEmpty())
            }
        }
    }

    @Test
    fun `gravel setting never enables pedestrian and cycle roads`() {
        for (road in listOf("path", "bridleway", "pedestrian", "footway", "steps", "cycleway")) {
            for (allowGravel in listOf(false, true)) {
                assertTrue(graph(way(road, "asphalt"), allowGravel).adjacency.isEmpty())
            }
        }
    }

    @Test
    fun `excluded gravel shortcut forces a paved detour`() {
        val graph = OsmRoadGraph.build(
            OverpassResponseData(nodes, listOf(
                OsmWay(10, listOf(1, 3), "unclassified", "gravel", WayDirection.BOTH),
                OsmWay(20, listOf(1, 2, 3), "unclassified", "asphalt", WayDirection.BOTH)
            )), RoutePreferences(allowGravel = false)
        )
        assertEquals(listOf(nodes[1], nodes[2], nodes[3]),
            requireNotNull(AStarRouter.findPath(graph, 1, 3)).pathPoints)
    }

    @Test
    fun `only unpaved connection returns no route when gravel is disabled`() {
        assertNull(AStarRouter.findPath(graph(way("tertiary", "gravel"), false), 1, 3))
    }

    @Test
    fun `known unpaved surface costs more than asphalt of the same road class`() {
        for (road in roadTypes) {
            val paved = graph(way(road, "asphalt"), true).adjacency.getValue(1).single()
            val gravel = graph(way(road, "gravel"), true).adjacency.getValue(1).single()
            assertTrue("$road should prefer asphalt", gravel.weightedCost > paved.weightedCost)
        }
    }

    private fun way(road: String, surface: String?) =
        OsmWay(10, listOf(1, 3), road, surface, WayDirection.BOTH)

    private fun graph(way: OsmWay, allowGravel: Boolean, avoidHighways: Boolean = true) =
        OsmRoadGraph.build(
            OverpassResponseData(nodes, listOf(way)),
            RoutePreferences(avoidHighways = avoidHighways, allowGravel = allowGravel)
        )
}
