package pl.example.gpxgenerator.generator

import pl.example.gpxgenerator.memory.RouteMemoryBudget
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.model.OsmRoadGraph
import java.io.InterruptedIOException
import kotlin.math.cos

/** Weak components for diagnostics, or strongly connected road networks for adaptive snapping.
 * The directed router still verifies every leg.
 * Persistent primitive arrays use about 12 bytes per node. Directed analysis also uses
 * temporary arrays for the condensed graph; built only for fallback/loop routing.
 */
internal class RoadComponents(private val graph: OsmRoadGraph, stronglyConnected: Boolean = false) {
    private val nodeCount = graph.nodes.size.also { RouteMemoryBudget.check("indeks połączeń dróg", it * 12L + 256) }
    private val ids = graph.nodes.keys.toLongArray().apply { sort() }
    private val parent = IntArray(ids.size) { -1 }

    init {
        var checkedNodes = 0
        for ((id, edges) in graph.adjacency) {
            if (checkedNodes++ and 1023 == 0) RouteMemoryBudget.check("analiza połączeń dróg", 64 * 1024L)
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Przerwano analizę dróg")
            val a = ids.binarySearch(id)
            if (a < 0) continue
            for (edge in edges) {
                if (stronglyConnected && graph.adjacency[edge.toNodeId].orEmpty().none { it.toNodeId == id }) continue
                val b = ids.binarySearch(edge.toNodeId)
                if (b < 0) continue
                var x = root(a); var y = root(b)
                if (x == y) continue
                if (parent[x] > parent[y]) { val swap = x; x = y; y = swap }
                parent[x] += parent[y]; parent[y] = x
            }
        }
        if (stronglyConnected) joinDirectedCycles()
    }

    /** Condense two-way streets first. Kosaraju then handles one-way roundabouts/cycles.
     * Iterative walks avoid recursion; only inter-component arcs need reverse adjacency.
     */
    private fun joinDirectedCycles() {
        val countRoots = parent.count { it < 0 }
        RouteMemoryBudget.check("analiza kierunków dróg", nodeCount * 9L + countRoots * 16L + 512)
        val roots = IntArray(countRoots)
        var rootCount = 0
        for (i in parent.indices) if (parent[i] < 0) roots[rootCount++] = i
        val forward = IntArray(ids.size) { -1 }
        val reverse = IntArray(ids.size) { -1 }
        fun arcs(action: (Int, Int) -> Unit) {
            for ((id, edges) in graph.adjacency) {
                if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Przerwano analizę kierunków dróg")
                val from = component(id)
                for (edge in edges) {
                    val to = component(edge.toNodeId)
                    if (from >= 0 && to >= 0 && from != to) action(from, to)
                }
            }
        }
        var count = 0
        arcs { _, _ -> count++ }
        RouteMemoryBudget.check("połączenia jednokierunkowe", count * 16L + countRoots * 12L + nodeCount + 512)
        val from = IntArray(count)
        val to = IntArray(count)
        val next = IntArray(count)
        val previous = IntArray(count)
        var ordinal = 0
        arcs { a, b ->
            from[ordinal] = a; to[ordinal] = b
            next[ordinal] = forward[a]; forward[a] = ordinal
            previous[ordinal] = reverse[b]; reverse[b] = ordinal
            ordinal++
        }
        val visited = BooleanArray(ids.size)
        val stack = IntArray(roots.size)
        val cursor = IntArray(roots.size)
        val order = IntArray(roots.size)
        var finished = 0
        for (seed in roots) {
            if (visited[seed]) continue
            var top = 0
            stack[0] = seed; cursor[0] = forward[seed]; visited[seed] = true
            while (top >= 0) {
                val edge = cursor[top]
                if (edge < 0) { order[finished++] = stack[top--]; continue }
                cursor[top] = next[edge]
                val target = to[edge]
                if (!visited[target]) {
                    visited[target] = true; top++
                    stack[top] = target; cursor[top] = forward[target]
                }
            }
        }
        visited.fill(false)
        for (i in finished - 1 downTo 0) {
            val seed = order[i]
            if (visited[seed]) continue
            var length = 1
            stack[0] = seed; visited[seed] = true
            while (length > 0) {
                val current = stack[--length]
                var x = root(seed); var y = root(current)
                if (x != y) {
                    if (parent[x] > parent[y]) { val swap = x; x = y; y = swap }
                    parent[x] += parent[y]; parent[y] = x
                }
                var edge = reverse[current]
                while (edge >= 0) {
                    val target = from[edge]
                    if (!visited[target]) { visited[target] = true; stack[length++] = target }
                    edge = previous[edge]
                }
            }
        }
    }

    private fun root(index: Int): Int {
        var current = index
        while (parent[current] >= 0) current = parent[current]
        var previous = index
        while (parent[previous] >= 0) { val next = parent[previous]; parent[previous] = current; previous = next }
        return current
    }

    fun component(id: Long): Int = ids.binarySearch(id).let { if (it < 0) -1 else root(it) }
    fun size(component: Int): Int = -parent[component]

    /** Best node in each nearby component, without sorting/retaining all graph nodes. */
    fun nearby(target: GeoPoint, maxKm: Double): Map<Int, GeoPoint> {
        val candidates = HashMap<Int, GeoPoint>()
        val distances = HashMap<Int, Double>()
        val scale = cos(Math.toRadians(target.latitude))
        val limit = (maxKm / 111.0) * (maxKm / 111.0)
        for ((id, edges) in graph.adjacency) {
            if (edges.isEmpty()) continue
            val point = graph.nodes[id] ?: continue
            val dx = (point.longitude - target.longitude) * scale
            val dy = point.latitude - target.latitude
            val squared = dx * dx + dy * dy
            if (squared > limit) continue
            val root = component(id)
            if (squared < (distances[root] ?: Double.POSITIVE_INFINITY) && point.distanceTo(target) <= maxKm) {
                candidates[root] = point; distances[root] = squared
            }
        }
        return candidates
    }

    fun allowed(component: Int): (Long) -> Boolean = { component(it) == component }
}
