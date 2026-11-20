package pl.example.gpxgenerator.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import pl.example.gpxgenerator.model.GeoPoint
import java.io.IOException

class OverpassValidationTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun `server remark rejects a response even when it contains elements`() {
        for (json in listOf(
            """{"remark":"runtime error: Query timed out","elements":[]}""",
            """{"elements":[],"remark":"runtime error: out of memory"}"""
        )) assertThrows(IOException::class.java) { OverpassParser.parse(json.reader()) }
    }

    @Test
    fun `missing elements array is not an empty successful response`() {
        assertThrows(IOException::class.java) { OverpassParser.parse("""{"version":0.6}""".reader()) }
    }

    @Test
    fun `missing referenced node rejects partial road data`() {
        assertThrows(IOException::class.java) {
            OverpassParser.parse("""{"elements":[
              {"type":"way","id":10,"nodes":[1,2],"tags":{"highway":"tertiary"}},
              {"type":"node","id":1,"lat":50,"lon":20}
            ]}""".reader())
        }
    }

    @Test
    fun `valid empty response remains distinguishable from server failure`() {
        val data = OverpassParser.parse("""{"elements":[]}""".reader())
        assertEquals(0, data.ways.size)
        assertEquals(0, data.nodes.size)
    }

    @Test
    fun `incomplete data in an existing cache is rejected without a format change`() {
        val file = temporaryFolder.newFile()
        val partial = OverpassResponseData(mapOf(1L to GeoPoint(50.0, 20.0)), listOf(
            OsmWay(10, listOf(1, 2), "tertiary", "asphalt", WayDirection.BOTH)
        ))
        OverpassCacheCodec.writeCacheFile(file, partial, 49.0, 19.0, 51.0, 21.0)
        org.junit.Assert.assertNull(OverpassCacheCodec.readCacheFile(file))
    }

    @Test
    fun `in-place pruning preserves all referenced nodes regardless of element order`() {
        val elements = listOf(
            """{"type":"way","id":10,"nodes":[1,2,1],"tags":{"highway":"tertiary","oneway":"-1"}}""",
            """{"type":"node","id":1,"lat":50,"lon":20}""",
            """{"type":"node","id":2,"lat":50.01,"lon":20.01}""",
            """{"type":"node","id":999,"lat":49,"lon":19}"""
        )
        for (order in listOf(elements, elements.reversed())) {
            val json = "{\"elements\":[${order.joinToString(",")}] }"
            val reader = object : java.io.StringReader(json) {
                override fun read(buffer: CharArray, offset: Int, length: Int): Int =
                    super.read(buffer, offset, minOf(length, 3))
            }
            val data = OverpassParser.parse(reader)
            assertEquals(mapOf(1L to GeoPoint(50.0, 20.0), 2L to GeoPoint(50.01, 20.01)), data.nodes)
            assertEquals(listOf(1L, 2L, 1L), data.ways.single().nodeIds)
            assertEquals(WayDirection.REVERSE, data.ways.single().direction)
        }
    }

    @Test
    fun `pruning preserves nodes referenced by an unsupported-direction way as before`() {
        val data = OverpassParser.parse("""{"elements":[
            {"type":"way","id":10,"nodes":[1,2],"tags":{"highway":"tertiary","oneway":"alternating"}},
            {"type":"node","id":1,"lat":50,"lon":20},
            {"type":"node","id":2,"lat":50.01,"lon":20.01},
            {"type":"node","id":999,"lat":49,"lon":19}
        ]}""".reader())
        assertEquals(setOf(1L, 2L), data.nodes.keys)
        assertEquals(0, data.ways.size)
    }
}
