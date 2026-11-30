package pl.example.gpxgenerator.model

import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.network.*
import java.util.Random

class CompactLongMapTest {
    @Test fun `empty and singleton maps implement normal map lookups and iteration`() {
        val empty = CompactLongMap<String>(emptyMap())
        assertTrue(empty.isEmpty())
        assertFalse(empty.containsKey(0))
        assertNull(empty[0])
        assertEquals(emptyMap<Long, String>(), empty)
        assertThrows(NoSuchElementException::class.java) { empty.entries.iterator().next() }
        val single = CompactLongMap(mapOf(0L to "zero"))
        assertEquals("zero", single[0])
        assertNull(single[1])
        assertEquals(listOf(0L), single.keys.toList())
        val iterator = single.entries.iterator()
        assertEquals(0L, iterator.next().key)
        assertFalse(iterator.hasNext())
        assertThrows(NoSuchElementException::class.java) { iterator.next() }
    }

    @Test fun `all long values including zero negatives and large ids are distinct`() {
        val keys = listOf(0L, -1L, 1L, Long.MIN_VALUE, Long.MAX_VALUE, 1L shl 32,
            9_007_199_254_740_992L, 9_007_199_254_740_993L)
        val source = keys.withIndex().associate { it.value to "value-${it.index}" }
        val compact = CompactLongMap(source)
        assertEquals(source, compact)
        assertEquals(source.hashCode(), compact.hashCode())
        keys.forEach { assertEquals(source[it], compact[it]) }
        assertNull(compact[2])
    }

    @Test fun `key entry and value views preserve arbitrary source iteration order`() {
        val source = linkedMapOf(9999L to "a", -9L to "b", 42L to "c", 0L to "d")
        val compact = CompactLongMap(source)
        assertEquals(source.keys.toList(), compact.keys.toList())
        assertEquals(source.values.toList(), compact.values.toList())
        assertEquals(source.entries.toList(), compact.entries.toList())
        assertEquals(source.entries, compact.entries)
        assertTrue(compact.entries.contains(java.util.AbstractMap.SimpleImmutableEntry(42L, "c")))
        assertFalse(compact.entries.contains(java.util.AbstractMap.SimpleImmutableEntry(42L, "wrong")))
        assertFalse(compact.entries.contains(java.util.AbstractMap.SimpleImmutableEntry(2L, "c")))
    }

    @Test fun `snapshot survives source mutation without copying the shared value objects`() {
        val point = GeoPoint(49.0, 20.0)
        val source = linkedMapOf(3L to point, 4L to GeoPoint(50.0, 21.0))
        val compact = CompactLongMap(source)
        source.clear()
        assertEquals(2, compact.size)
        assertSame(point, compact[3])
        assertEquals(listOf(3L, 4L), compact.keys.toList())
    }

    @Test fun `random hits misses and repeated views match HashMap at several table sizes`() {
        val random = Random(4201)
        for (size in listOf(2, 3, 6, 12, 24, 49, 1000, 5000)) {
            val source = HashMap<Long, Int>()
            repeat(size) { source[random.nextLong()] = it }
            val compact = CompactLongMap(source)
            assertEquals(source, compact)
            assertEquals(compact, source)
            assertEquals(source.keys.toList(), compact.keys.toList())
            source.forEach { (key, value) -> assertEquals(value, compact[key]) }
            repeat(1000) {
                val key = random.nextLong()
                assertEquals(source[key], compact[key])
                assertEquals(source.containsKey(key), compact.containsKey(key))
            }
        }
    }

    @Test fun `colliding Java hashes retain source order including tree bins`() {
        val source = HashMap<Long, Int>(256)
        repeat(200) { index ->
            val key = (index.toLong() shl 32) or index.toLong()
            assertEquals(0, key.hashCode())
            source[key] = index
        }
        val compact = CompactLongMap(source)
        assertEquals(source, compact)
        assertEquals(source.entries.toList(), compact.entries.toList())
        repeat(200) { index -> assertEquals(index, compact[(index.toLong() shl 32) or index.toLong()]) }
    }

    @Test fun `map bridge does not coerce nonlong or null keys`() {
        val compact = CompactLongMap(mapOf(0L to "zero", 1L to "one"))
        @Suppress("UNCHECKED_CAST") val generic = compact as Map<Any?, String>
        assertNull(generic[1])
        assertNull(generic[null])
        assertNull(generic["1"])
        assertFalse(generic.containsKey(1))
        assertEquals("one", generic[1L])
    }

    @Test fun `graph keeps first latitude order distances and original points after node map freeze`() {
        val nodes = linkedMapOf(99L to GeoPoint(49.0, 20.0), 3L to GeoPoint(50.0, 20.01), 2L to GeoPoint(50.0, 20.02))
        val data = OverpassResponseData(nodes, listOf(OsmWay(1, listOf(3, 2), "tertiary", "asphalt", WayDirection.BOTH)))
        val graph = OsmRoadGraph.build(data, RoutePreferences())
        assertEquals(nodes.entries.toList(), graph.nodes.entries.toList())
        assertSame(nodes[3], graph.nodes[3])
        assertEquals(nodes.values.first(), graph.nodes.values.first())
        assertEquals(2, graph.adjacency.values.sumOf { it.size })
    }
}
