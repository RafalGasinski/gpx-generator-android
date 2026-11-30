package pl.example.gpxgenerator.generator

import pl.example.gpxgenerator.memory.RouteMemoryBudget

/** One growing primitive table replaces gScore, cameFrom and closedSet. Never iterated by A*.
 * All Long values are valid IDs, including virtual negative nodes. Flags carry occupancy.
 */
internal class RoutingState(initialCapacity: Int = 1024) {
    private var capacity = initialCapacity.also { require(it >= 4 && it and (it - 1) == 0) }
    private var keys = LongArray(capacity)
    private var costs = DoubleArray(capacity)
    private var parents = LongArray(capacity)
    private var distances = DoubleArray(capacity)
    private var flags = ByteArray(capacity)
    private var size = 0

    private fun slot(id: Long): Int {
        var value = id
        value = (value xor (value ushr 33)) * -49064778989728563L
        value = (value xor (value ushr 33)) * -4265267296055464877L
        var index = (value xor (value ushr 33)).toInt() and (capacity - 1)
        while (flags[index].toInt() != 0 && keys[index] != id) index = (index + 1) and (capacity - 1)
        return index
    }
    fun cost(id: Long): Double = slot(id).let { if (flags[it].toInt() == 0) Double.MAX_VALUE else costs[it] }
    fun isClosed(id: Long): Boolean = flags[slot(id)].toInt() and 2 != 0
    fun close(id: Long) { val at = slot(id); check(flags[at].toInt() != 0); flags[at] = (flags[at].toInt() or 2).toByte() }
    fun hasParent(id: Long): Boolean = flags[slot(id)].toInt() and 4 != 0
    fun parent(id: Long): Long = parents[slot(id)]
    fun distance(id: Long): Double = slot(id).let { if (flags[it].toInt() and 4 == 0) 0.0 else distances[it] }

    fun start(id: Long) { put(id,0.0,0,0.0,false) }
    fun improve(id: Long, cost: Double, parent: Long, distance: Double) { put(id,cost,parent,distance,true) }

    private fun put(id: Long, cost: Double, parent: Long, distance: Double, hasParent: Boolean) {
        var at = slot(id)
        if (flags[at].toInt() == 0) {
            if (size >= capacity * 3 / 4) { grow(); at = slot(id) }
            size++
        }
        keys[at] = id; costs[at] = cost; parents[at] = parent; distances[at] = distance
        flags[at] = (1 or (if (hasParent) 4 else 0) or (flags[at].toInt() and 2)).toByte()
    }

    private fun grow() {
        require(capacity < 1 shl 29) { "Za duży obszar wyszukiwania" }
        val nextCapacity = capacity * 2
        RouteMemoryBudget.check("tablica robocza A*", nextCapacity * 33L + 256)
        val oldKeys = keys; val oldCosts = costs; val oldParents = parents
        val oldDistances = distances; val oldFlags = flags
        capacity = nextCapacity
        keys = LongArray(capacity); costs = DoubleArray(capacity); parents = LongArray(capacity)
        distances = DoubleArray(capacity); flags = ByteArray(capacity)
        for (i in oldFlags.indices) {
            if (oldFlags[i].toInt() == 0) continue
            val at = slot(oldKeys[i])
            keys[at] = oldKeys[i]; costs[at] = oldCosts[i]; parents[at] = oldParents[i]
            distances[at] = oldDistances[i]; flags[at] = oldFlags[i]
        }
    }
}
