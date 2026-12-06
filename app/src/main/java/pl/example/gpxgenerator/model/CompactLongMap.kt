package pl.example.gpxgenerator.model

import pl.example.gpxgenerator.memory.RouteMemoryBudget

/**
 * Immutable snapshot for non-null values, with primitive keys and no per-key map nodes/Longs.
 * Iteration slots preserve the source map's exact order, independently of our probe order.
 * This matters for the first latitude used by graph construction and for deterministic callers.
 */
internal class CompactLongMap<V : Any>(source: Map<Long, V>) : AbstractMap<Long, V>() {
    override val size: Int = source.size
    private val capacity = capacityFor(size).also {
        RouteMemoryBudget.check("kompaktowanie węzłów", it * 16L + size * 4L + 256)
    }
    private val keysTable = LongArray(capacity)
    private val valuesTable = arrayOfNulls<Any>(capacity)
    private val iterationSlots = IntArray(size)
    private val mask = capacity - 1

    init {
        var ordinal = 0
        for ((key, value) in source) {
            var slot = hash(key) and mask
            while (valuesTable[slot] != null) slot = (slot + 1) and mask
            keysTable[slot] = key
            valuesTable[slot] = value
            iterationSlots[ordinal++] = slot
        }
    }

    @Suppress("UNCHECKED_CAST")
    override fun get(key: Long): V? {
        val slot = findSlot(key)
        return if (slot < 0) null else valuesTable[slot] as V
    }

    override fun containsKey(key: Long): Boolean = findSlot(key) >= 0

    override val entries: Set<Map.Entry<Long, V>> = object : AbstractSet<Map.Entry<Long, V>>() {
        override val size: Int get() = this@CompactLongMap.size

        override fun contains(element: Map.Entry<Long, V>): Boolean {
            val slot = findSlot(element.key)
            return slot >= 0 && valuesTable[slot] == element.value
        }

        override fun iterator(): Iterator<Map.Entry<Long, V>> = object : Iterator<Map.Entry<Long, V>> {
            private var ordinal = 0
            override fun hasNext(): Boolean = ordinal < size

            @Suppress("UNCHECKED_CAST")
            override fun next(): Map.Entry<Long, V> {
                if (!hasNext()) throw NoSuchElementException()
                val slot = iterationSlots[ordinal++]
                return Entry(keysTable[slot], valuesTable[slot] as V)
            }
        }
    }

    internal val slotCapacity: Int get() = capacity
    internal fun slotOf(key: Long): Int = findSlot(key)
    internal fun keyAtSlot(slot: Int): Long = keysTable[slot]
    @Suppress("UNCHECKED_CAST")
    internal fun valueAtSlot(slot: Int): V = valuesTable[slot] as V

    private fun findSlot(key: Long): Int {
        if (size == 0) return -1
        var slot = hash(key) and mask
        while (valuesTable[slot] != null) {
            if (keysTable[slot] == key) return slot
            slot = (slot + 1) and mask
        }
        return -1
    }

    private class Entry<V : Any>(override val key: Long, override val value: V) : Map.Entry<Long, V> {
        override fun equals(other: Any?): Boolean = other is Map.Entry<*, *> && key == other.key && value == other.value
        override fun hashCode(): Int = key.hashCode() xor value.hashCode()
        override fun toString(): String = "$key=$value"
    }

    companion object {
        private fun capacityFor(size: Int): Int {
            if (size == 0) return 0
            // At most 75% occupancy guarantees a terminating unsuccessful linear probe.
            val minimum = (size.toLong() * 4 + 2) / 3
            require(minimum <= (1L shl 30)) { "Map too large" }
            var capacity = 1
            while (capacity < minimum) capacity = capacity shl 1
            return capacity
        }

        private fun hash(key: Long): Int {
            // Mix all 64 bits; keys with identical Long.hashCode must not form a single cluster.
            var value = key
            value = (value xor (value ushr 33)) * -49064778989728563L
            value = (value xor (value ushr 33)) * -4265267296055464877L
            return (value xor (value ushr 33)).toInt()
        }
    }
}
