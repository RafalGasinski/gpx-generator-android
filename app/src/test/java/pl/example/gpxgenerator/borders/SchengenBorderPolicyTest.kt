package pl.example.gpxgenerator.borders

import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.model.*
import pl.example.gpxgenerator.network.*
import pl.example.gpxgenerator.generator.*
import java.io.IOException

class SchengenBorderPolicyTest {
    private fun p(x: Double, y: Double = 50.0) = GeoPoint(y,x)
    private fun country(code: String, west: Double, east: Double) = CountryBoundary(code,code,
        listOf(BoundaryPolygon(BoundaryRing(doubleArrayOf(west,49.0,east,49.0,east,51.0,west,51.0,west,49.0)))))
    private val countries = mapOf("PL" to country("PL",19.0,20.0), "CZ" to country("CZ",20.0,21.0),
        "DE" to country("DE",10.0,11.0), "SK" to country("SK",30.0,31.0), "LT" to country("LT",40.0,41.0))
    private fun policy(enabled: Boolean, start: GeoPoint = p(19.9)) = SchengenBorderPolicy.create(start,enabled,countries::getValue)
    private fun way(id: Long, vararg nodes: Long, direction: WayDirection = WayDirection.BOTH) =
        OsmWay(id,nodes.toList(),"tertiary","asphalt",direction)

    @Test fun `domestic default loads only starting country and rejects a foreign stop`() {
        val loaded = mutableListOf<String>()
        val policy = SchengenBorderPolicy.create(p(19.9),false) { loaded.add(it);countries.getValue(it) }
        assertEquals(listOf("PL"),loaded)
        assertEquals(setOf("PL"),policy.allowedCountries)
        policy.validateStop(p(19.8),"Via 1")
        assertThrows(IOException::class.java) { policy.validateStop(p(20.1),"Via 1") }
        assertFalse(policy.allowsSegment(p(19.9),p(20.1)))
    }

    @Test fun `enabling permits shared internal border but not territory outside the supported union`() {
        val policy = policy(true)
        assertTrue(policy.allowsSegment(p(19.9),p(20.1)))
        policy.validateStop(p(20.1),"Meta")
        assertFalse(policy.allowsSegment(p(20.9),p(21.1)))
        assertThrows(IOException::class.java) { policy.validateStop(p(21.1),"Meta") }
        // Both ends in supported countries still cannot jump across an unsupported country.
        assertFalse(policy.allowsSegment(p(19.9),p(30.1)))
    }

    @Test fun `disabled uses foreign starting country and ambiguous border start needs resolution`() {
        val policy = policy(false,p(20.1))
        assertEquals(setOf("CZ"),policy.allowedCountries)
        assertThrows(IOException::class.java) { policy.validateStop(p(19.9),"Meta") }
        assertThrows(IOException::class.java) { policy(false,p(20.0)) }
        assertThrows(IOException::class.java) { policy(true,p(25.0)) }
    }

    @Test fun `graph restriction removes both directions and checks each source segment once`() {
        val nodes = mapOf(1L to p(19.8),2L to p(19.9),3L to p(20.1),4L to p(20.2))
        val roads = OverpassResponseData(nodes,listOf(way(1,1,2,3,4)))
        var calls = 0
        val policy = policy(false)
        val graph = OsmRoadGraph.build(roads,RoutePreferences()) { a,b -> calls++;policy.allowsSegment(a,b) }
        assertEquals(3,calls)
        assertEquals(listOf(2L),graph.adjacency[1L]!!.map { it.toNodeId })
        assertEquals(listOf(1L),graph.adjacency[2L]!!.map { it.toNodeId })
        assertTrue(graph.adjacency[3L].isNullOrEmpty())
        assertNull(AStarRouter.findPath(graph,1,4))
        val open = OsmRoadGraph.build(roads,RoutePreferences(),policy(true)::allowsSegment)
        assertNotNull(AStarRouter.findPath(open,1,4))
    }

    @Test fun `missing nodes and ineligible ways do not shift admission bits and oneway is preserved`() {
        val nodes = mapOf(1L to p(19.8),2L to p(19.9),3L to p(20.1))
        val roads = OverpassResponseData(nodes,listOf(
            way(0,1,2).copy(highwayType="motorway"),way(1,1,999,3),
            way(2,1,2,direction=WayDirection.FORWARD),way(3,2,3)))
        val graph = OsmRoadGraph.buildOwned(roads,RoutePreferences(),segmentAllowed=policy(false)::allowsSegment)
        assertNotNull(AStarRouter.findPath(graph,1,2))
        assertNull(AStarRouter.findPath(graph,2,1))
        assertNull(AStarRouter.findPath(graph,1,3))
    }

    @Test fun `virtual snaps and user via use only allowed full road segments`() {
        val nodes = mapOf(1L to p(19.8),2L to p(19.9),3L to p(20.1),4L to p(20.2))
        val roads = OverpassResponseData(nodes,listOf(way(1,1,2,3,4)))
        val policy = policy(true)
        val graph = OsmRoadGraph.build(roads,RoutePreferences(),policy::allowsSegment)
        val start = p(19.85); val end = p(20.15); val via = p(20.05)
        val route = ViaRoutePlanner.findPath(graph,start,end,listOf(via),adaptStops=true)
        assertEquals(via,route.viaPoints.single())
        policy.validateRoute(route.path.pathPoints)
        val domestic = OsmRoadGraph.build(roads,RoutePreferences(),policy(false)::allowsSegment)
        assertThrows(IOException::class.java) { RoadRoutePlanner.findPath(domestic,p(20.05),end) }
    }

    @Test fun `loop uses filtered graph and cannot regain excluded foreign edges`() {
        val start = p(19.99)
        val plan = LoopRoutePlanner.plan(start,10.0,90.0)
        val via = plan.alternatives.first()
        val roads = OverpassResponseData(mapOf(1L to start,2L to via[0],3L to via[1]),listOf(way(1,1,2,3,1)))
        val open = policy(true,start)
        val graph = OsmRoadGraph.build(roads,RoutePreferences(),open::allowsSegment)
        val loop = LoopRoutePlanner.findPath(graph,plan)
        open.validateRoute(loop.route.path.pathPoints)
        val domestic = OsmRoadGraph.build(roads,RoutePreferences(),policy(false,start)::allowsSegment)
        assertThrows(IOException::class.java) { LoopRoutePlanner.findPath(domestic,plan) }
    }

    @Test fun `final route check rejects a segment that exits and reenters allowed territory`() {
        assertThrows(IOException::class.java) { policy(true).validateRoute(listOf(p(19.9),p(30.1))) }
    }
    @Test fun `uniform cell cache cannot hide a tiny enclave inside the cell`() {
        val hole = BoundaryRing(doubleArrayOf(19.923,50.023,19.924,50.023,19.924,50.024,19.923,50.024,19.923,50.023))
        val pl = CountryBoundary("PL","PL",listOf(BoundaryPolygon(countries.getValue("PL").polygons[0].outer,listOf(hole))))
        val policy = SchengenBorderPolicy.create(p(19.9),false) { if (it == "PL") pl else countries.getValue(it) }
        assertFalse(policy.allowsSegment(p(19.91,50.0235),p(19.94,50.0235)))
        assertTrue(policy.allowsSegment(p(19.91,50.025),p(19.94,50.025)))
        assertFalse(policy.allowsSegment(p(19.94,50.0235),p(19.91,50.0235)))
    }

    @Test fun `cached cell admission agrees with exact geometry on deterministic small road segments`() {
        val policy = policy(false)
        val country = countries.getValue("PL")
        val random = kotlin.random.Random(22)
        repeat(2000) {
            val from = p(random.nextDouble(19.85,20.15),random.nextDouble(49.85,50.15))
            val to = p(from.longitude + random.nextDouble(-0.02,0.02),from.latitude + random.nextDouble(-0.02,0.02))
            assertEquals(country.segment(from,to) != SegmentCountryRelation.OUTSIDE,policy.allowsSegment(from,to))
        }
    }

    @Test fun `whole graph inside a country can skip segment callbacks without changing edge order`() {
        val policy = policy(false)
        val data = OverpassResponseData(mapOf(1L to p(19.8),2L to p(19.9),3L to p(19.95)),listOf(way(1,1,2,3)))
        val filter = policy.graphSegmentFilter(data.nodes)
        assertNull(filter)
        val fast = OsmRoadGraph.build(data,RoutePreferences(),filter)
        val exact = OsmRoadGraph.build(data,RoutePreferences(),policy::allowsSegment)
        assertEquals(exact.adjacency.keys.toList(),fast.adjacency.keys.toList())
        assertEquals(exact.adjacency,fast.adjacency)
    }

    @Test fun `actual complete way geometry outside country keeps exact filtering`() {
        val policy = policy(false)
        // Request pins could both be inside PL; source way geometry can still extend into CZ.
        val nodes = mapOf(1L to p(19.8),2L to p(19.9),3L to p(20.1))
        val filter = policy.graphSegmentFilter(nodes)
        assertNotNull(filter)
        assertFalse(requireNotNull(filter)(nodes.getValue(2),nodes.getValue(3)))
        assertNotNull(policy.graphSegmentFilter(emptyMap()))
    }

    @Test fun `enclave enclosed by graph envelope prevents whole area shortcut`() {
        val hole = BoundaryRing(doubleArrayOf(19.923,50.023,19.924,50.023,19.924,50.024,19.923,50.024,19.923,50.023))
        val pl = CountryBoundary("PL","PL",listOf(BoundaryPolygon(countries.getValue("PL").polygons[0].outer,listOf(hole))))
        val policy = SchengenBorderPolicy.create(p(19.9),false) { if (it=="PL") pl else countries.getValue(it) }
        val from = p(19.91,50.0235);val to = p(19.94,50.0235)
        val filter = policy.graphSegmentFilter(mapOf(1L to from,2L to to))
        assertNotNull(filter)
        assertFalse(requireNotNull(filter)(from,to))
    }

}
