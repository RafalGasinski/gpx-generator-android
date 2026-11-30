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
    @Test fun `memory refusal during parsing aborts without trying next provider`() {
        var requests = 0
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests++
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("test").body(String(json).toResponseBody()).build()
        }.build()
        val mib = pl.example.gpxgenerator.memory.MemoryBudget.MIB
        val budget = pl.example.gpxgenerator.memory.MemoryBudget({ if (requests > 0) 3*mib else 0 },2*mib,0)
        assertThrows(pl.example.gpxgenerator.memory.RoutingMemoryException::class.java) {
            pl.example.gpxgenerator.memory.RouteMemoryBudget.run(budget) {
                OverpassNetwork(callFactory = client,endpoints = endpoints).fetch(bounds)
            }
        }
        assertEquals(1,requests)
    }

    @Test
    fun `optional ch endpoint sends key only to ch and retains public fallback`() {
        val configured = OverpassNetwork.endpointsForTesting("test-key")
        val requests = mutableListOf<okhttp3.Request>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests.add(chain.request())
            val first = requests.size == 1
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(if (first) 502 else 200).message("test")
                .body((if (first) "Bad Gateway" else String(json)).toResponseBody()).build()
        }.build()
        val progress = mutableListOf<String>()
        val data = OverpassNetwork(callFactory = client, endpoints = configured)
            .fetch(bounds, onProgress = { progress.add(it) })
        assertEquals("overpass.ch", configured.first().provider)
        assertEquals("test-key", requests.first().header("X-API-Key"))
        assertNull(requests.last().header("X-API-Key"))
        assertFalse(requests.first().url.toString().contains("test-key"))
        assertFalse(progress.joinToString().contains("test-key"))
        assertFalse(data.diagnostics!!.describe().contains("test-key"))
        assertEquals(OverpassNetwork.DEFAULT_ENDPOINTS, configured.drop(1))
        assertEquals(OverpassNetwork.DEFAULT_ENDPOINTS, OverpassNetwork.endpointsForTesting(" "))
    }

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
    fun `default endpoints prefer independent providers before de`() {
        val urls = OverpassNetwork.DEFAULT_ENDPOINTS.map { it.url }
        assertEquals(listOf(
            "https://ovp.dresel.systems/api/interpreter",
            "https://overpass.private.coffee/api/interpreter",
            "https://overpass-api.de/api/interpreter"
        ), urls)
        assertFalse(urls.any { "kumi" in it })
        assertFalse(urls.any { "mail.ru" in it || "vk" in it })
        assertEquals(3, OverpassNetwork.DEFAULT_ENDPOINTS.map { it.provider }.distinct().size)
    }

    @Test
    fun `European failure and private coffee timeout fall back to de without Russian endpoints`() {
        val requested = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requested.add(chain.request().url.host)
            if (chain.request().url.host == "overpass.private.coffee") throw SocketTimeoutException("private.coffee timeout")
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(if (chain.request().url.host == "ovp.dresel.systems") 502 else 200)
                .message("test").body(json.toResponseBody()).build()
        }.build()
        val result = OverpassNetwork(client).fetch(bounds)
        assertEquals(listOf("ovp.dresel.systems", "overpass.private.coffee", "overpass-api.de"), requested)
        assertEquals(3, result.diagnostics!!.attempts.size)
        assertEquals(OverpassFailure.HTTP, result.diagnostics!!.attempts[0].failure)
        assertEquals(OverpassFailure.TIMEOUT, result.diagnostics!!.attempts[1].failure)
        assertNull(result.diagnostics!!.attempts[2].failure)
    }

    @Test
    fun `regional instance is skipped outside its supported area or across its boundary`() {
        for (bounds in listOf(RoadBounds(35.0, 139.0, 36.0, 140.0), RoadBounds(54.0, 20.0, 55.1, 21.0))) {
            val requested = mutableListOf<String>()
            val client = OkHttpClient.Builder().addInterceptor { chain ->
                requested.add(chain.request().url.host)
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body(json.toResponseBody()).build()
            }.build()
            val result = OverpassNetwork(client).fetch(bounds)
            assertEquals(listOf("overpass.private.coffee"), requested)
            assertEquals(1, result.diagnostics!!.attempts.size)
        }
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

    @Test
    fun `header latency and body reads are separate from processing time`() {
        val (attempt, readMs) = measuredAttempt(failRead = false)
        assertEquals(20L, attempt.headersMs)
        assertEquals(readMs, attempt.bodyReadMs)
        assertEquals(9L, attempt.processingMs)
        assertEquals(attempt.elapsedMs, attempt.headersMs!! + attempt.bodyReadMs!! + attempt.processingMs!!)
        assertTrue(attempt.describe().contains("Do nagłówków HTTP: 20 ms"))
        assertTrue(attempt.describe().contains("przetwarzanie poza odczytem: 9 ms"))
    }

    @Test
    fun `body read timeout includes the failing read in timing`() {
        val (attempt, readMs) = measuredAttempt(failRead = true)
        assertEquals(OverpassFailure.TIMEOUT, attempt.failure)
        assertEquals(20L, attempt.headersMs)
        assertEquals(readMs, attempt.bodyReadMs)
        assertTrue(readMs > 0)
        assertEquals(9L, attempt.processingMs)
    }

    private fun measuredAttempt(failRead: Boolean): Pair<OverpassAttempt, Long> {
        var clockNs = 0L
        var rawReadNs = 0L
        var closed = false
        val buffer = Buffer().write(json)
        val source = object : Source {
            override fun read(sink: Buffer, byteCount: Long): Long {
                clockNs += 5_000_000
                rawReadNs += 5_000_000
                if (failRead) throw SocketTimeoutException("simulated wait")
                return buffer.read(sink, minOf(byteCount, 32))
            }
            override fun timeout() = Timeout.NONE
            override fun close() {
                if (!closed) clockNs += 9_000_000
                closed = true
            }
        }.buffer()
        val body = object : ResponseBody() {
            override fun contentType() = null
            override fun contentLength() = -1L
            override fun source() = source
        }
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            clockNs += 20_000_000
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(body).build()
        }.build()
        val network = OverpassNetwork(client, endpoints.take(1),
            nowMs = { clockNs / 1_000_000 }, readNowNs = { clockNs })
        val diagnostics = if (failRead) {
            assertThrows(OverpassFetchException::class.java) { network.fetch(bounds) }.diagnostics
        } else requireNotNull(network.fetch(bounds).diagnostics)
        assertTrue(closed)
        return diagnostics.attempts.single() to (rawReadNs / 1_000_000)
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
