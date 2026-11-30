package pl.example.gpxgenerator.generator

import org.junit.Assert.*
import org.junit.Test
import java.util.Random

class RoutingStateTest {
    @Test fun `all Long ids including virtual ids survive rehash with closed and parent state`() {
        val state = RoutingState(4)
        val ids = listOf(0L,Long.MIN_VALUE,Long.MAX_VALUE,-1L,1L,9_007_199_254_740_993L) +
            (1L..3000L).map { (it shl 32) or it }
        state.start(Long.MIN_VALUE)
        for ((i,id) in ids.withIndex()) {
            if (id == Long.MIN_VALUE) continue
            state.improve(id,i.toDouble(),Long.MIN_VALUE,i / 10.0)
            if (i % 2 == 0) state.close(id)
        }
        assertFalse(state.hasParent(Long.MIN_VALUE))
        for ((i,id) in ids.withIndex()) {
            if (id == Long.MIN_VALUE) continue
            assertEquals(i.toDouble(),state.cost(id),0.0)
            assertEquals(i / 10.0,state.distance(id),0.0)
            assertEquals(Long.MIN_VALUE,state.parent(id))
            assertEquals(i % 2 == 0,state.isClosed(id))
        }
        assertEquals(Double.MAX_VALUE,state.cost(-99),0.0)
        assertFalse(state.isClosed(-99))
    }

    @Test fun `random improvements and repeated keys match reference records`() {
        val random = Random(70)
        val state = RoutingState(4)
        val reference = HashMap<Long,Triple<Double,Long,Double>>()
        repeat(20_000) {
            val id = random.nextInt(2000).toLong()
            val cost = random.nextDouble()*100
            val parent = random.nextLong()
            val distance = random.nextDouble()
            state.improve(id,cost,parent,distance)
            reference[id] = Triple(cost,parent,distance)
        }
        for ((id,record) in reference) {
            assertEquals(record.first,state.cost(id),0.0)
            assertEquals(record.second.toLong(),state.parent(id))
            assertEquals(record.third,state.distance(id),0.0)
        }
    }
}
