package pl.example.gpxgenerator.offline.packs

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** Per-read bounded pool; common ASCII tags avoid a new decoder/CharBuffer/String per way. */
internal class SurfaceTagDecoder {
    private val cache = arrayOfNulls<String>(256)
    private val utf8 = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)

    fun decode(bytes: ByteArray, length: Int): String {
        require(length in 0..1024 && length <= bytes.size)
        var hash = 0
        for (i in 0 until length) {
            val byte = bytes[i].toInt()
            if (byte < 0) {
                // Non-ASCII is uncommon, but must retain strict UTF-8 validation and exact text.
                utf8.reset()
                return utf8.decode(ByteBuffer.wrap(bytes, 0, length)).toString()
            }
            hash = hash * 31 + byte
        }
        val slot = hash and 255
        val cached = cache[slot]
        if (cached != null && cached.length == length) {
            var equal = true
            for (i in 0 until length) if (cached[i].code != bytes[i].toInt()) { equal = false; break }
            if (equal) return cached
        }
        // Every input byte was checked as ASCII, a valid subset of UTF-8.
        return String(bytes, 0, length, Charsets.US_ASCII).also { cache[slot] = it }
    }
}
