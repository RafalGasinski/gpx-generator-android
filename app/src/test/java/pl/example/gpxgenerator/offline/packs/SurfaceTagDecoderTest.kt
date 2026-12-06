package pl.example.gpxgenerator.offline.packs

import org.junit.Assert.*
import org.junit.Test
import java.nio.charset.CharacterCodingException

class SurfaceTagDecoderTest {
    @Test fun `hash collisions cannot change surface classification`() {
        val decoder = SurfaceTagDecoder()
        for (value in listOf("asphalt","unpaved","Aa","BB","Aa","asphalt","","gravel","paving_stones")) {
            val bytes = value.toByteArray(Charsets.UTF_8)
            assertEquals(value,decoder.decode(bytes,bytes.size))
        }
        val bytes = "asphalt".toByteArray()
        assertSame(decoder.decode(bytes,bytes.size),decoder.decode(bytes.copyOf(),bytes.size))
    }

    @Test fun `unicode stays exact and unused buffer tail is not decoded`() {
        val decoder = SurfaceTagDecoder()
        val scratch = ByteArray(1024) { 0xff.toByte() }
        for (value in listOf("żółć","asphalt","é","", "żółć".repeat(100))) {
            val bytes = value.toByteArray(Charsets.UTF_8)
            bytes.copyInto(scratch)
            assertEquals(value,decoder.decode(scratch,bytes.size))
        }
    }

    @Test fun `malformed UTF8 never falls back to replacement characters or a cached value`() {
        val decoder = SurfaceTagDecoder()
        assertEquals("asphalt",decoder.decode("asphalt".toByteArray(),7))
        for (bad in listOf(byteArrayOf(0xc3.toByte()),byteArrayOf(0xff.toByte()),byteArrayOf(0xc0.toByte(),0xaf.toByte()))) {
            assertThrows(CharacterCodingException::class.java) { decoder.decode(bad,bad.size) }
        }
        assertEquals("żółć",decoder.decode("żółć".toByteArray(),8))
        assertThrows(IllegalArgumentException::class.java) { decoder.decode(ByteArray(1025),1025) }
    }
}
