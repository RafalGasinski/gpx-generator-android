package pl.example.gpxgenerator.memory

import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.generator.*
import pl.example.gpxgenerator.model.*

class RouteMemoryBudgetTest {
    private val mib = MemoryBudget.MIB

    @Test fun `reserve follows actual device limit with bounded overhead`() {
        assertEquals(16*mib,MemoryBudget({0},128*mib).reserveBytes)
        assertEquals(32*mib,MemoryBudget({0},256*mib).reserveBytes)
        assertEquals(32*mib,MemoryBudget({0},512*mib).reserveBytes)
    }

    @Test fun `large planned allocation refused before budget boundary is crossed`() {
        var used = 200*mib
        val budget = MemoryBudget({used},256*mib)
        budget.check("fits",24*mib)
        val error = assertThrows(RoutingMemoryException::class.java) { budget.check("large array",25*mib) }
        assertEquals("large array",error.stage)
        used = 225*mib
        assertThrows(RoutingMemoryException::class.java) { budget.check("pressure") }
    }

    @Test fun `production policy permits GC pressure instead of rejecting a previously working route`() {
        val budget = MemoryBudget({244*mib},256*mib,reserveBytes = 0,enforceHeadroom = false)
        budget.check("high usage")
        budget.check("table growth",20*mib)
        assertThrows(RoutingMemoryException::class.java) { budget.check("impossible allocation",257*mib) }
    }

    @Test fun `oversized request cannot overflow arithmetic`() {
        assertThrows(RoutingMemoryException::class.java) { MemoryBudget({1},256*mib).check("huge",Long.MAX_VALUE) }
    }

    @Test fun `scoped budget is removed even when checkpoint fails`() {
        assertThrows(RoutingMemoryException::class.java) {
            RouteMemoryBudget.run(MemoryBudget({0},100,0)) { RouteMemoryBudget.check("stop",101) }
        }
        RouteMemoryBudget.check("unscoped",Long.MAX_VALUE)
    }

    @Test fun `nested scopes restore previous budget`() {
        RouteMemoryBudget.run(MemoryBudget({0},100,0)) {
            assertThrows(RoutingMemoryException::class.java) {
                RouteMemoryBudget.run(MemoryBudget({0},10,0)) { RouteMemoryBudget.check("inner",11) }
            }
            RouteMemoryBudget.check("outer",99)
            assertThrows(RoutingMemoryException::class.java) { RouteMemoryBudget.check("outer",101) }
        }
    }

    @Test fun `queue growth checks the new array`() {
        RouteMemoryBudget.run(MemoryBudget({0},200,0)) {
            val guard = QueueGrowthGuard("queue")
            guard.beforeInsert(10)
            assertThrows(RoutingMemoryException::class.java) { guard.beforeInsert(11) }
        }
    }

    private fun graph() = OsmRoadGraph(mapOf(1L to GeoPoint(50.0,20.0),2L to GeoPoint(50.0,20.01)),mapOf(
        1L to listOf(OsmGraphEdge(1,2,0.7,1.0,"tertiary")),
        2L to listOf(OsmGraphEdge(2,1,0.7,1.0,"tertiary"))))

    @Test fun `A star refuses insufficient budget instead of reporting no connection`() {
        val graph = graph()
        val error = assertThrows(RoutingMemoryException::class.java) {
            RouteMemoryBudget.run(MemoryBudget({0},1024,0)) { AStarRouter.findPath(graph,1,2) }
        }
        assertEquals("A*",error.stage)
    }

    @Test fun `via failure propagates memory refusal without fallback attempts`() {
        val graph = graph()
        val messages = ArrayList<String>()
        assertThrows(RoutingMemoryException::class.java) {
            RouteMemoryBudget.run(MemoryBudget({0},1024,0)) {
                ViaRoutePlanner.findPath(graph,graph.nodes.getValue(1),graph.nodes.getValue(2),adaptStops = true,onProgress = messages::add)
            }
        }
        assertEquals(1,messages.size)
        assertFalse(messages.single().contains("1 km"))
    }

    @Test fun `loop memory refusal is not converted to another direction request`() {
        val graph = graph()
        val plan = LoopRoutePlanner.plan(graph.nodes.getValue(1),10.0,180.0)
        assertThrows(RoutingMemoryException::class.java) {
            RouteMemoryBudget.run(MemoryBudget({0},32,0)) { LoopRoutePlanner.findPath(graph,plan) }
        }
    }
}
