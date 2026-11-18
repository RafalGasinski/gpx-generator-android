package pl.example.gpxgenerator.network

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.CancellationException
import java.util.zip.GZIPOutputStream

/** Responses are supplied by an interceptor; no sockets, servers, internet or sleeps. */
class OverpassNetworkTest {
    private val bounds = RoadBounds(49.0, 19.0, 51.0, 21.0)
    private val json = """{"elements":[
      {"type":"way","id":10,"nodes":[1,2],"tags":{"highway":"tertiary"}},
      {"type":"node","id":1,"lat":50,"lon":20},
      {"type":"node","id":2,"lat":50,"lon":20.01}
    ]}""".toByteArray()
    private val endpoints = listOf(
        OverpassEndpoint("https://first.example/api/interpreter", "first"),
        OverpassEndpoint("https://second.example/api/interpreter", "second"),
        OverpassEndpoint("https://third.example/api/interpreter", "first")
    )

    @Test
    fun `successful response reports consumed bytes and node and way counts`() {
        val result = network(listOf(Reply(200, json))).fetch(bounds)
        val diagnostics = requireNotNull(result.diagnostics)
        val attempt = diagnostics.attempts.single()
        assertEquals(json.size.toLong(), result.payloadSizeBytes)
        assertEquals(json.size.toLong(), attempt.receivedBytes)
        assertEquals(json.size.toLong(), attempt.decodedBytes)
        assertEquals(2, attempt.nodeCount)
        assertEquals(1, attempt.wayCount)
        assertEquals(200, attempt.httpCode)
        assertNull(attempt.failure)
    }

    @Test
    fun `gzip counts compressed body separately from decoded JSON`() {
        val compressed = ByteArrayOutputStream().also { output ->
            GZIPOutputStream(output).use { it.write(json) }
        }.toByteArray()
        val result = network(listOf(Reply(200, compressed, gzip = true))).fetch(bounds)
        assertEquals(compressed.size.toLong(), result.payloadSizeBytes)
        assertEquals(json.size.toLong(), result.diagnostics!!.decodedBytes)
        assertEquals(1, result.ways.size)
    }

    @Test
    fun `502 failover retains error and sums bytes from failed and successful attempts`() {
        val errors = "Bad Gateway".toByteArray()
        val events = mutableListOf<OverpassAttempt>()
        val result = network(listOf(Reply(502, errors), Reply(200, json))).fetch(bounds, onAttempt = { events.add(it) })
        assertEquals(2, events.size)
        assertEquals(OverpassFailure.HTTP, events[0].failure)
        assertEquals(502, events[0].httpCode)
        assertTrue(events[0].detail!!.contains("Bad Gateway"))
        assertNull(events[1].failure)
        assertEquals((errors.size + json.size).toLong(), result.payloadSizeBytes)
        assertEquals(events, result.diagnostics!!.attempts)
    }

    @Test
    fun `timeout is distinct from HTTP failure and may fail over`() {
        val result = network(listOf(SocketTimeoutException("read timed out"), Reply(200, json))).fetch(bounds)
        val attempt = result.diagnostics!!.attempts.first()
        assertEquals(OverpassFailure.TIMEOUT, attempt.failure)
        assertNull(attempt.httpCode)
        assertEquals(0, attempt.receivedBytes)
    }

    @Test
    fun `connection failure is classified separately`() {
        val result = network(listOf(IOException("connection refused"), Reply(200, json))).fetch(bounds)
        assertEquals(OverpassFailure.NETWORK, result.diagnostics!!.attempts.first().failure)
    }

    @Test
    fun `server remark with HTTP 200 is retried and never returned as road data`() {
        val error = """{"elements":[],"remark":"runtime error: Query timed out"}""".toByteArray()
        val result = network(listOf(Reply(200, error), Reply(200, json))).fetch(bounds)
        assertEquals(OverpassFailure.SERVER_REMARK, result.diagnostics!!.attempts.first().failure)
        assertEquals(1, result.ways.size)
    }

    @Test
    fun `malformed JSON is classified separately and can fail over`() {
        val result = network(listOf(Reply(200, "<html>gateway</html>".toByteArray()), Reply(200, json))).fetch(bounds)
        assertEquals(OverpassFailure.INVALID_RESPONSE, result.diagnostics!!.attempts.first().failure)
    }

    @Test
    fun `partial graph is rejected and may fail over`() {
        val partial = """{"elements":[{"type":"way","id":10,"nodes":[1,2],"tags":{"highway":"tertiary"}}]}""".toByteArray()
        val result = network(listOf(Reply(200, partial), Reply(200, json))).fetch(bounds)
        assertEquals(OverpassFailure.INCOMPLETE_DATA, result.diagnostics!!.attempts.first().failure)
    }

    @Test
    fun `all failures expose the diagnostic history to the UI`() {
        val exception = assertThrows(OverpassFetchException::class.java) {
            network(listOf(Reply(502), SocketTimeoutException("timeout"), Reply(504))).fetch(bounds)
        }
        assertEquals(3, exception.diagnostics.attempts.size)
        assertTrue(exception.message!!.contains("HTTP 502"))
        assertTrue(exception.message!!.contains("TIMEOUT"))
        assertTrue(exception.message!!.contains("bbox="))
    }

    @Test
    fun `429 skips another address belonging to the same provider`() {
        val requested = mutableListOf<String>()
        val exception = assertThrows(OverpassFetchException::class.java) {
            network(listOf(Reply(429), Reply(502)), requested).fetch(bounds)
        }
        assertEquals(listOf("first.example", "second.example"), requested)
        assertEquals(2, exception.diagnostics.attempts.size)
    }

    @Test
    fun `400 query error does not repeat identical query on remaining servers`() {
        val requested = mutableListOf<String>()
        assertThrows(OverpassFetchException::class.java) {
            network(listOf(Reply(400)), requested).fetch(bounds)
        }
        assertEquals(1, requested.size)
    }

    @Test
    fun `valid empty result is not retried on other endpoints`() {
        val requested = mutableListOf<String>()
        val result = network(listOf(Reply(200, """{"elements":[]}""".toByteArray())), requested).fetch(bounds)
        assertTrue(result.ways.isEmpty())
        assertEquals(1, requested.size)
    }

    @Test
    fun `elapsed times and total budget use injected monotonic clock without sleeping`() {
        var clock = 0L
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            clock += 150
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(502).message("failure").body(ByteArray(0).toResponseBody()).build()
        }.build()
        val exception = assertThrows(OverpassFetchException::class.java) {
            OverpassNetwork(client, endpoints, nowMs = { clock }, budgetMs = 100).fetch(bounds)
        }
        assertEquals(1, exception.diagnostics.attempts.size)
        assertEquals(150, exception.diagnostics.attempts.single().elapsedMs)
        assertTrue(exception.budgetExceeded)
    }

    @Test
    fun `cancellation is propagated without starting another attempt`() {
        assertThrows(CancellationException::class.java) {
            network(listOf(CancellationException("cancelled"))).fetch(bounds)
        }
    }

    @Test
    fun `default endpoint order prefers z and removes the old Kumi alias`() {
        val urls = OverpassNetwork.DEFAULT_ENDPOINTS.map { it.url }
        assertEquals("https://z.overpass-api.de/api/interpreter", urls.first())
        assertEquals(3, urls.size)
        assertFalse(urls.any { "kumi" in it })
        assertEquals(2, OverpassNetwork.DEFAULT_ENDPOINTS.map { it.provider }.distinct().size)
    }

    @Test
    fun `broken gzip is an invalid response and preserves byte measurements`() {
        val bytes = "not a gzip stream".toByteArray()
        val result = network(listOf(Reply(200, bytes, gzip = true), Reply(200, json))).fetch(bounds)
        val failed = result.diagnostics!!.attempts.first()
        assertEquals(OverpassFailure.INVALID_RESPONSE, failed.failure)
        assertTrue(failed.receivedBytes > 0)
        assertEquals(0, failed.decodedBytes)
    }

    @Test
    fun `body closed after partial timeout and consumed bytes retained on failover`() {
        val prefix = "{\"elements\":".toByteArray()
        val buffer = Buffer().write(prefix)
        var closed = false
        val source = object : Source {
            override fun read(sink: Buffer, byteCount: Long): Long {
                if (buffer.size == 0L) throw SocketTimeoutException("body read timed out")
                return buffer.read(sink, minOf(4, byteCount))
            }
            override fun timeout() = Timeout.NONE
            override fun close() { closed = true }
        }.buffer()
        val partialBody = object : ResponseBody() {
            override fun contentType() = null
            override fun contentLength() = -1L
            override fun source() = source
        }
        var requestCount = 0
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK")
                .body(if (requestCount++ == 0) partialBody else json.toResponseBody()).build()
        }.build()
        val result = OverpassNetwork(client, endpoints).fetch(bounds)
        val failed = result.diagnostics!!.attempts.first()
        assertTrue(closed)
        assertEquals(OverpassFailure.TIMEOUT, failed.failure)
        assertEquals(prefix.size.toLong(), failed.receivedBytes)
        assertEquals(prefix.size.toLong(), failed.decodedBytes)
        assertEquals((prefix.size + json.size).toLong(), result.payloadSizeBytes)
    }

    private data class Reply(val code: Int, val body: ByteArray = ByteArray(0), val gzip: Boolean = false)

    private fun network(replies: List<Any>, requested: MutableList<String> = mutableListOf()): OverpassNetwork {
        var index = 0
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requested.add(chain.request().url.host)
            assertEquals("POST", chain.request().method)
            assertEquals("gzip", chain.request().header("Accept-Encoding"))
            assertNull(chain.request().header("Connection"))
            assertTrue("Unexpected extra request", index < replies.size)
            when (val action = replies[index++]) {
                is Exception -> throw action
                is Reply -> Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(action.code).message("test response").body(action.body.toResponseBody())
                    .apply { if (action.gzip) header("Content-Encoding", "gzip") }.build()
                else -> error("Unsupported test reply")
            }
        }.build()
        return OverpassNetwork(client, endpoints)
    }
}
