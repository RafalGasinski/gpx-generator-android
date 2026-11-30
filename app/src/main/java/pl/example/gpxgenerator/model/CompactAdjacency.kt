package pl.example.gpxgenerator.model

/** Shares the existing node hash index; no second set of boxed IDs or HashMap entries.
 * Traversal slots preserve the former adjacency HashMap iteration order for snap ties.
 */
internal class CompactAdjacency(
    private val nodes: CompactLongMap<GeoPoint>,
    private val order: IntArray,
    private val lists: Array<List<OsmGraphEdge>?>
) : AbstractMap<Long, List<OsmGraphEdge>>() {
    override val size: Int get() = order.size
    override fun get(key: Long): List<OsmGraphEdge>? = nodes.slotOf(key).let { if (it < 0) null else lists[it] }
    override fun containsKey(key: Long): Boolean = get(key) != null
    override val entries: Set<Map.Entry<Long,List<OsmGraphEdge>>> = object : AbstractSet<Map.Entry<Long,List<OsmGraphEdge>>>() {
        override val size: Int get() = order.size
        override fun iterator(): Iterator<Map.Entry<Long,List<OsmGraphEdge>>> = object : Iterator<Map.Entry<Long,List<OsmGraphEdge>>> {
            private var next = 0
            override fun hasNext(): Boolean = next < order.size
            override fun next(): Map.Entry<Long,List<OsmGraphEdge>> {
                if (!hasNext()) throw NoSuchElementException()
                val slot = order[next++]
                return Entry(nodes.keyAtSlot(slot),requireNotNull(lists[slot]))
            }
        }
    }
    private class Entry(override val key: Long, override val value: List<OsmGraphEdge>) : Map.Entry<Long,List<OsmGraphEdge>> {
        override fun equals(other: Any?): Boolean = other is Map.Entry<*,*> && key == other.key && value == other.value
        override fun hashCode(): Int = key.hashCode() xor value.hashCode()
    }
}
