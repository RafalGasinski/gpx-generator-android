package pl.example.gpxgenerator.network

import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.generator.AStarRouter
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.model.OsmRoadGraph
import pl.example.gpxgenerator.model.RoutePreferences
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit

/** Real parser and HTTP orchestration, supplied entirely with in-memory responses. */
class RoadDataDownloaderTest {
    private val bounds = RoadBounds(50.0, 20.0, 50.5, 21.0)
    private val endpoints = listOf(OverpassEndpoint("https://first.example/api/interpreter", "first"))
    private val json = """{"elements":[
      {"type":"way","id":10,"nodes":[1,2],"tags":{"highway":"tertiary","surface":"asphalt"}},
      {"type":"node","id":1,"lat":50.1,"lon":20.1},
      {"type":"node","id":2,"lat":50.25,"lon":20.1}
    ]}"""
    private val data get() = OverpassParser.parse(json.reader())

    @Test
    fun `cold load uses bounded sequential queries and deduplicates overlapping geometry`() {
        val requested = mutableListOf<String>()
        val cache = MemoryCache()
        val downloader = RoadDataDownloader(network(requested) { _, request ->
            val query = (request.body as FormBody).value(0)
            assertTrue(query.contains("out body;"))
            assertTrue(query.contains("out skel qt;"))
            assertFalse(query.contains("out geom"))
            Reply()
        }, cache)
        val result = downloader.fetch(bounds)
        assertEquals(4, requested.size)
        assertEquals(4, cache.entries.size)
        assertEquals(data.nodes, result.nodes)
        assertEquals(data.ways, result.ways)
        assertFalse(result.fromCache)
        val diagnostics = requireNotNull(result.diagnostics)
        assertEquals(4, diagnostics.download!!.completedParts)
        assertEquals(4, diagnostics.download!!.downloadedParts)
        assertEquals(3, diagnostics.download!!.duplicateWays)
        assertEquals(6, diagnostics.download!!.duplicateNodes)
        assertEquals(2, diagnostics.download!!.nodeCount)
        assertEquals(1, diagnostics.download!!.wayCount)
        assertTrue(diagnostics.attempts.all {
            requireNotNull(it.queryBounds).approximateAreaKm2 <= RoadRegionPlanner.MAX_PART_AREA_KM2
        })
        assertEquals(4 * json.toByteArray().size.toLong(), result.payloadSizeBytes)
    }

    @Test
    fun `second load uses all cached parts with no HTTP`() {
        val requested = mutableListOf<String>()
        val downloader = RoadDataDownloader(network(requested) { _, _ -> Reply() }, MemoryCache())
        val first = downloader.fetch(bounds)
        val second = downloader.fetch(bounds)
        assertEquals(4, requested.size)
        assertEquals(first.nodes, second.nodes)
        assertEquals(first.ways, second.ways)
        assertTrue(second.fromCache)
        assertEquals(0L, second.payloadSizeBytes)
        assertTrue(second.diagnostics!!.attempts.isEmpty())
        assertEquals(4, second.diagnostics!!.download!!.cachedParts)
    }

    @Test
    fun `failed load preserves completed parts and retry downloads only missing parts`() {
        val requested = mutableListOf<String>()
        val cache = MemoryCache()
        var fail = true
        val downloader = RoadDataDownloader(network(requested) { index, _ ->
            if (fail && index == 1) Reply(502) else Reply()
        }, cache)
        val exception = assertThrows(OverpassFetchException::class.java) { downloader.fetch(bounds) }
        assertEquals(1, cache.entries.size)
        assertEquals(1, exception.diagnostics.download!!.completedParts)
        assertEquals(2, exception.diagnostics.attempts.size)
        fail = false
        val result = downloader.fetch(bounds)
        assertEquals(5, requested.size) // two initial calls, then only three missing fragments
        assertEquals(4, result.diagnostics!!.download!!.completedParts)
        assertEquals(1, result.diagnostics!!.download!!.cachedParts)
        assertEquals(3, result.diagnostics!!.download!!.downloadedParts)
    }

    @Test
    fun `old whole-area cache bypasses partitioning and HTTP`() {
        val requested = mutableListOf<String>()
        val legacy = MemoryCache().apply { entries[bounds] = data }
        val result = RoadDataDownloader(network(requested) { _, _ -> error("No request expected") },
            MemoryCache(), legacy).fetch(bounds)
        assertTrue(requested.isEmpty())
        assertEquals(data.ways, result.ways)
        assertTrue(result.fromCache)
        assertEquals(1, result.diagnostics!!.download!!.cachedParts)
    }

    @Test
    fun `mixed cache and network load fetches only uncovered regions`() {
        val requested = mutableListOf<String>()
        val cache = MemoryCache().apply {
            entries[RoadRegionPlanner.plan(bounds)[0]] = data
            entries[RoadRegionPlanner.plan(bounds)[2]] = data
        }
        val result = RoadDataDownloader(network(requested) { _, _ -> Reply() }, cache).fetch(bounds)
        assertEquals(2, requested.size)
        assertEquals(2, result.diagnostics!!.download!!.cachedParts)
        assertEquals(2, result.diagnostics!!.download!!.downloadedParts)
        assertFalse(result.fromCache)
        assertEquals(2 * json.toByteArray().size.toLong(), result.payloadSizeBytes)
    }

    @Test
    fun `empty successful parts are cached and are not repeatedly requested`() {
        val requested = mutableListOf<String>()
        val downloader = RoadDataDownloader(network(requested) { _, _ -> Reply(body = """{"elements":[]}""") }, MemoryCache())
        assertTrue(downloader.fetch(bounds).ways.isEmpty())
        assertTrue(downloader.fetch(bounds).fromCache)
        assertEquals(4, requested.size)
    }

    @Test
    fun `shared boundary nodes connect the same full road geometry after merge`() {
        val requested = mutableListOf<String>()
        val shared = """{"elements":[
          {"type":"way","id":10,"nodes":[1,2],"tags":{"highway":"tertiary","surface":"asphalt"}},
          {"type":"way","id":20,"nodes":[2,3,4],"tags":{"highway":"tertiary","surface":"asphalt"}},
          {"type":"node","id":1,"lat":50.1,"lon":20.1},
          {"type":"node","id":2,"lat":50.25,"lon":20.1},
          {"type":"node","id":3,"lat":50.25,"lon":20.5},
          {"type":"node","id":4,"lat":50.4,"lon":20.7}
        ]}"""
        val result = RoadDataDownloader(network(requested) { _, _ -> Reply(body = shared) }, MemoryCache()).fetch(bounds)
        val graph = OsmRoadGraph.build(result, RoutePreferences())
        val path = requireNotNull(AStarRouter.findPath(graph, 1, 4))
        assertEquals(listOf(result.nodes[1], result.nodes[2], result.nodes[3], result.nodes[4]), path.pathPoints)
        assertEquals(2, result.ways.size)
    }

    @Test
    fun `fresh network restriction overrides a duplicate old cached permission`() {
        val requested = mutableListOf<String>()
        val cache = MemoryCache().apply { entries[RoadRegionPlanner.plan(bounds)[0]] = data }
        val restricted = json.replace("\"surface\":\"asphalt\"", "\"surface\":\"asphalt\",\"motorcycle\":\"no\"")
        val result = RoadDataDownloader(network(requested) { _, _ -> Reply(body = restricted) }, cache).fetch(bounds)
        assertEquals(MotorcycleAccess.RESTRICTED, result.ways.single().motorcycleAccess)
        assertNull(AStarRouter.findPath(OsmRoadGraph.build(result, RoutePreferences()), 1, 2))
    }

    @Test
    fun `working endpoint is preferred for subsequent fragments`() {
        val requested = mutableListOf<String>()
        val providers = endpoints + OverpassEndpoint("https://second.example/api/interpreter", "second")
        RoadDataDownloader(network(requested, providers) { _, request ->
            if (request.url.host == "first.example") Reply(502) else Reply()
        }, MemoryCache()).fetch(bounds)
        assertEquals(listOf("first.example", "second.example", "second.example", "second.example", "second.example"), requested)
    }

    @Test
    fun `429 provider stays excluded across fragments of one download`() {
        val requested = mutableListOf<String>()
        val providers = endpoints + OverpassEndpoint("https://second.example/api/interpreter", "second")
        var successes = 0
        val downloader = RoadDataDownloader(network(requested, providers) { _, request ->
            if (request.url.host == "first.example") Reply(429)
            else if (successes++ == 0) Reply() else Reply(502)
        }, MemoryCache())
        assertThrows(OverpassFetchException::class.java) { downloader.fetch(bounds) }
        assertEquals(listOf("first.example", "second.example", "second.example"), requested)
    }

    @Test
    fun `network budget is shared instead of reset per fragment`() {
        var clock = 0L
        val requested = mutableListOf<String>()
        val timeouts = mutableListOf<Long>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requested.add(chain.request().url.host)
            timeouts.add(TimeUnit.NANOSECONDS.toMillis(chain.call().timeout().timeoutNanos()))
            clock += 40
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(json.toResponseBody()).build()
        }.build()
        val network = OverpassNetwork(client, endpoints, nowMs = { clock })
        val downloader = RoadDataDownloader(network, MemoryCache(), nowMs = { clock }, budgetMs = 100)
        val exception = assertThrows(OverpassFetchException::class.java) { downloader.fetch(bounds) }
        assertTrue(exception.budgetExceeded)
        assertEquals(listOf(100L, 60L, 20L), timeouts)
        assertEquals(3, requested.size)
        assertTrue(exception.diagnostics.download!!.completedParts < 4)
    }

    @Test
    fun `cache write failure is reported but does not discard complete downloaded data`() {
        val cache = MemoryCache().apply { failWrite = true }
        val result = RoadDataDownloader(network(mutableListOf()) { _, _ -> Reply() }, cache).fetch(bounds)
        assertEquals(data.ways, result.ways)
        assertEquals(CacheWriteStatus.FAILED, result.diagnostics!!.cache!!.write!!.status)
        assertTrue(cache.entries.isEmpty())
    }

    @Test
    fun `cancellation does not trigger another fragment or a partial route`() {
        val requested = mutableListOf<String>()
        val cache = MemoryCache()
        val downloader = RoadDataDownloader(network(requested) { index, _ ->
            if (index == 1) throw CancellationException("cancelled") else Reply()
        }, cache)
        assertThrows(CancellationException::class.java) { downloader.fetch(bounds) }
        assertEquals(2, requested.size)
        assertEquals(1, cache.entries.size)
    }

    private data class Reply(val code: Int = 200, val body: String = "")

    private fun network(
        requested: MutableList<String>,
        providers: List<OverpassEndpoint> = endpoints,
        reply: (Int, Request) -> Reply
    ): OverpassNetwork {
        var index = 0
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requested.add(chain.request().url.host)
            val action = reply(index++, chain.request())
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(action.code).message("test")
                .body((action.body.ifEmpty { json }).toResponseBody()).build()
        }.build()
        return OverpassNetwork(client, providers)
    }

    private class MemoryCache : RoadDataCache {
        val entries = linkedMapOf<RoadBounds, OverpassResponseData>()
        var failWrite = false
        override fun lookup(bounds: RoadBounds): CacheLookupResult {
            val stored = entries.entries.filter { it.key.contains(bounds) }.minByOrNull { it.key.approximateAreaKm2 }
            val data = stored?.let { CachedRoadData(it.value, it.key.minLat, it.key.minLon, it.key.maxLat, it.key.maxLon, 0) }
            return CacheLookupResult(data, CacheLookupStats(0, 0, 0, entries.size, if (data == null) 0 else 1, 0, data != null))
        }
        override fun save(data: OverpassResponseData, bounds: RoadBounds): CacheWriteStats {
            if (failWrite) return CacheWriteStats(0, 0, 0, 0, CacheWriteStatus.FAILED, "test failure")
            entries[bounds] = data.copy(fromCache = true, payloadSizeBytes = 0, diagnostics = null)
            return CacheWriteStats(0, 0, 0, 1, CacheWriteStatus.WRITTEN)
        }
    }
}
