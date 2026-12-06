package pl.example.gpxgenerator.offline.packs

import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.model.GeoPoint

class TileNodeTableTest {
    @Test fun `coordinates remain exact and duplicate IDs never overwrite an existing node`() {
        val nodes = TileNodeTable(2)
        assertTrue(nodes.put(1,501234567,-201234567))
        val slot = nodes.slotOf(1)
        assertTrue(nodes.matches(slot,GeoPoint(50.1234567,-20.1234567)))
        assertFalse(nodes.put(1,0,0))
        assertEquals(501234567,nodes.latitudeE7(nodes.slotOf(1)))
        assertEquals(-1,nodes.slotOf(2))
        assertEquals(-1,nodes.slotOf(0))
    }

    @Test fun `full width IDs and keys with identical boxed hashcodes are distinct`() {
        val nodes = TileNodeTable(2000)
        val ids = (1L..2000L).map { (it shl 32) or it }
        for ((i,id) in ids.withIndex()) assertTrue(nodes.put(id,i,-i))
        for ((i,id) in ids.withIndex()) {
            val slot = nodes.slotOf(id)
            assertTrue(slot>=0)
            assertEquals(i,nodes.latitudeE7(slot))
            assertEquals(-i,nodes.longitudeE7(slot))
        }
        assertEquals(-1,nodes.slotOf(Long.MAX_VALUE))
        val large = TileNodeTable(2)
        val a = 9_007_199_254_741_001L
        assertTrue(large.put(a,1,2));assertTrue(large.put(a+1,3,4))
        assertNotEquals(large.slotOf(a),large.slotOf(a+1))
    }

    @Test fun `declared bounds prevent overfilling and empty table lookup terminates`() {
        val nodes = TileNodeTable(0)
        assertEquals(-1,nodes.slotOf(1))
        assertThrows(IllegalStateException::class.java) { nodes.put(1,0,0) }
        assertThrows(IllegalArgumentException::class.java) { TileNodeTable(250001) }
    }
}
