package pl.example.gpxgenerator.network

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import pl.example.gpxgenerator.model.GeoPoint
import java.io.File
import java.util.concurrent.TimeUnit

/** Real small local files, no Android Context, network or sleeping. */
class OverpassDiskCacheTest {
    @get:Rule val temporaryFolder = TemporaryFolder()
    private val bounds = RoadBounds(49.0, 19.0, 51.0, 21.0)
    private val data = OverpassResponseData(
        mapOf(1L to GeoPoint(50.0, 20.0), 2L to GeoPoint(50.0, 20.01)),
        listOf(OsmWay(10, listOf(1, 2), "tertiary", "asphalt", WayDirection.REVERSE))
    )

    @Test fun `memory refusal is not hidden as a corrupt cache miss`() {
        val directory = temporaryFolder.newFolder()
        val cache = OverpassDiskCache(directory)
        cache.save(data,bounds)
        val file = directory.listFiles()!!.single()
        val original = file.readText()
        assertThrows(pl.example.gpxgenerator.memory.RoutingMemoryException::class.java) {
            pl.example.gpxgenerator.memory.RouteMemoryBudget.run(
                pl.example.gpxgenerator.memory.MemoryBudget({0},64,0)) { cache.lookup(bounds) }
        }
        assertEquals(original,file.readText())
    }

    @Test
    fun `missing cache reports a miss with no file reads`() {
        val result = OverpassDiskCache(File(temporaryFolder.root, "missing")).lookup(bounds)
        assertNull(result.data)
        assertFalse(result.stats.hit)
        assertEquals(0, result.stats.filesFound)
        assertEquals(0, result.stats.filesRead)
        assertEquals(0L, result.stats.readFileBytes)
        assertEquals(0, result.stats.errors)
    }

    @Test
    fun `write reports actual file size and cache hit preserves road data`() {
        val directory = temporaryFolder.newFolder()
        var clock = 0L
        val cache = OverpassDiskCache(directory, nowMs = { clock.also { clock += 7 } })
        val write = cache.save(data, bounds)
        val file = directory.listFiles()!!.single()
        assertEquals(CacheWriteStatus.WRITTEN, write.status)
        assertEquals(file.length(), write.fileSizeBytes)
        assertTrue(write.fileSizeBytes > 0)
        assertTrue(write.writeMs > 0)
        assertTrue(write.elapsedMs >= write.cleanupMs + write.writeMs)

        val result = cache.lookup(RoadBounds(49.5, 19.5, 50.5, 20.5))
        assertEquals(data.ways, requireNotNull(result.data).data.ways)
        assertEquals(data.nodes, result.data.data.nodes)
        assertTrue(result.stats.hit)
        assertEquals(1, result.stats.filesRead)
        assertEquals(file.length(), result.stats.readFileBytes)
        assertTrue(result.stats.readMs > 0)
        assertTrue(result.stats.elapsedMs >= result.stats.cleanupMs + result.stats.readMs)
    }

    @Test
    fun `miss skips decoding nonmatching graphs by reading only metadata`() {
        val directory = temporaryFolder.newFolder()
        val cache = OverpassDiskCache(directory)
        cache.save(data, bounds)
        cache.save(data, RoadBounds(48.0, 18.0, 49.0, 19.0))

        val result = cache.lookup(RoadBounds(52.0, 22.0, 53.0, 23.0))
        assertNull(result.data)
        assertEquals(2, result.stats.filesFound)
        assertEquals(0, result.stats.filesRead)
        assertEquals(0L, result.stats.readFileBytes)
        assertEquals(0, result.stats.errors)
        assertEquals(0, result.stats.invalidFiles)
        assertEquals(2, result.stats.metadataFilesRead)
    }

    @Test
    fun `empty road data skips writing rather than claiming success`() {
        val directory = temporaryFolder.newFolder()
        val result = OverpassDiskCache(directory).save(OverpassResponseData(emptyMap(), emptyList()), bounds)
        assertEquals(CacheWriteStatus.SKIPPED, result.status)
        assertEquals(0L, result.fileSizeBytes)
        assertTrue(directory.listFiles()!!.isEmpty())
    }

    @Test
    fun `write failure is reported without throwing away a usable route`() {
        val blocker = temporaryFolder.newFile()
        val result = OverpassDiskCache(File(blocker, "cannot-create")).save(data, bounds)
        assertEquals(CacheWriteStatus.FAILED, result.status)
        assertNotNull(result.detail)
        assertEquals(0L, result.fileSizeBytes)
    }

    @Test
    fun `malformed file read is counted and exposes a nonfatal error`() {
        val directory = temporaryFolder.newFolder()
        val broken = File(directory, "broken.json").apply { writeText("not-json") }
        val result = OverpassDiskCache(directory).lookup(bounds)
        assertNull(result.data)
        assertEquals(0, result.stats.filesRead)
        assertEquals(0L, result.stats.readFileBytes)
        assertEquals(1, result.stats.metadataFilesRead)
        assertEquals(1, result.stats.errors)
        assertNotNull(result.stats.detail)
    }

    @Test
    fun `legacy file is counted as invalid and removed`() {
        val directory = temporaryFolder.newFolder()
        File(directory, "legacy.json").writeText("""{"version":2}""")
        val result = OverpassDiskCache(directory).lookup(bounds)
        assertEquals(1, result.stats.invalidFiles)
        assertEquals(0, result.stats.filesRead)
        assertEquals(1, result.stats.metadataFilesRead)
        assertEquals(0, result.stats.errors)
        assertTrue(directory.listFiles()!!.isEmpty())
    }

    @Test
    fun `expired files are removed before graph reads`() {
        val directory = temporaryFolder.newFolder()
        val cache = OverpassDiskCache(directory)
        cache.save(data, bounds)
        directory.listFiles()!!.single().setLastModified(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(15))
        val result = cache.lookup(bounds)
        assertNull(result.data)
        assertEquals(0, result.stats.filesRead)
        assertTrue(directory.listFiles()!!.isEmpty())
    }

    @Test
    fun `diagnostics separate cache from HTTP without losing attempt details`() {
        val lookup = CacheLookupStats(2_000, 100, 1_800, 2, 2, 500, false)
        val write = CacheWriteStats(110_000, 10, 109_900, 50_000_000, CacheWriteStatus.WRITTEN)
        val timing = CacheDiagnostics(lookup, 48_000, write, 160_500)
        val attempt = OverpassAttempt("https://example.test/api/interpreter", 48_000, 200, 12, 66, 2, 1)
        val diagnostics = OverpassDiagnostics(bounds, listOf(attempt), timing)
        assertEquals(500L, timing.otherMs)
        assertEquals(12L, diagnostics.receivedBytes)
        val description = diagnostics.describe()
        assertTrue(description.contains("odczyt i odtworzenie grafów 1800 ms"))
        assertTrue(description.contains("serializacja i zapis 109900 ms"))
        assertTrue(description.contains("wszystkie próby: 48000 ms"))
        assertTrue(description.contains("HTTP 200"))
        assertTrue(description.contains("ich łączny rozmiar 500 B"))
    }

    @Test
    fun `cache hit diagnostic reports no HTTP or write stage`() {
        val timing = CacheDiagnostics(CacheLookupStats(400, 10, 380, 1, 1, 1000, true), 0, null, 400)
        assertEquals(0L, timing.otherMs)
        assertTrue(timing.describe().contains("Zapis cache: nie wykonywano"))
        assertTrue(timing.describe().contains("wszystkie próby: 0 ms"))
    }

    @Test
    fun `interrupted replacement keeps the previous complete cache file`() {
        val directory = temporaryFolder.newFolder()
        val cache = OverpassDiskCache(directory)
        cache.save(data, bounds)
        val target = directory.listFiles()!!.single()
        val originalContent = target.readText()
        val brokenWays = object : AbstractList<OsmWay>() {
            override val size = 1
            override fun get(index: Int): OsmWay = throw java.io.IOException("simulated write failure")
        }
        val result = cache.save(data.copy(ways = brokenWays), bounds)
        assertEquals(CacheWriteStatus.FAILED, result.status)
        assertEquals(originalContent, target.readText())
        assertEquals(data.ways, requireNotNull(cache.lookup(bounds).data).data.ways)
        assertEquals(1, directory.listFiles()!!.size)
    }

    @Test
    fun `clear removes disk entries and next lookup misses without changing route data`() {
        val directory = temporaryFolder.newFolder()
        val cache = OverpassDiskCache(directory)
        cache.save(data, bounds)
        assertTrue(cache.clear().isSuccess)
        assertNull(cache.lookup(bounds).data)
        assertEquals(2, data.nodes.size)
        assertEquals(1, data.ways.size)
        assertTrue(cache.clear().isSuccess)
        assertEquals(CacheWriteStatus.WRITTEN, cache.save(data, bounds).status)
    }

    @Test
    fun `empty part can be cached so it is not fetched repeatedly`() {
        val cache = OverpassDiskCache(temporaryFolder.newFolder(), allowEmpty = true)
        assertEquals(CacheWriteStatus.WRITTEN,
            cache.save(OverpassResponseData(emptyMap(), emptyList()), bounds).status)
        val result = cache.lookup(bounds)
        assertTrue(result.stats.hit)
        assertTrue(requireNotNull(result.data).data.ways.isEmpty())
    }

    @Test
    fun `close bounding boxes no longer overwrite one rounded filename`() {
        val directory = temporaryFolder.newFolder()
        val cache = OverpassDiskCache(directory)
        val second = bounds.copy(minLat = bounds.minLat + 0.001)
        cache.save(data, bounds)
        cache.save(data, second)
        assertEquals(2, directory.listFiles()!!.size)
        assertEquals(bounds.minLat, requireNotNull(cache.lookup(bounds).data).minLat, 0.0)
        assertEquals(second.minLat, requireNotNull(cache.lookup(second).data).minLat, 0.0)
    }

    @Test
    fun `smallest enclosing cache is selected before decoding graph`() {
        val cache = OverpassDiskCache(temporaryFolder.newFolder())
        cache.save(data, bounds)
        val smaller = RoadBounds(49.5, 19.5, 50.5, 20.5)
        cache.save(data, smaller)
        val result = cache.lookup(RoadBounds(49.8, 19.8, 50.2, 20.2))
        assertEquals(smaller.minLat, requireNotNull(result.data).minLat, 0.0)
        assertEquals(1, result.stats.filesRead)
        assertEquals(2, result.stats.metadataFilesRead)
    }

    @Test
    fun `nonmatching file with bad graph body is skipped without parsing that body`() {
        val directory = temporaryFolder.newFolder()
        File(directory, "elsewhere.json").writeText("""
            {"version":3,"minLat":40,"minLon":10,"maxLat":41,"maxLon":11,"nodes": NOT_JSON
        """.trimIndent())
        val result = OverpassDiskCache(directory).lookup(bounds)
        assertNull(result.data)
        assertEquals(0, result.stats.filesRead)
        assertEquals(1, result.stats.metadataFilesRead)
        assertEquals(0, result.stats.errors)
    }

    @Test
    fun `cache size is pruned after save without evicting the newest normal entry`() {
        val directory = temporaryFolder.newFolder()
        val cache = OverpassDiskCache(directory, maxCacheSizeBytes = 1000)
        var lastBounds = bounds
        repeat(6) { index ->
            lastBounds = bounds.copy(minLat = 48.0 + index * 0.1)
            assertEquals(CacheWriteStatus.WRITTEN, cache.save(data, lastBounds).status)
            assertTrue(directory.listFiles()!!.sumOf { it.length() } <= 1000)
        }
        assertNotNull(cache.lookup(lastBounds).data)
    }

    @Test
    fun `oversized entry is skipped instead of leaving cache over budget`() {
        val directory = temporaryFolder.newFolder()
        val result = OverpassDiskCache(directory, maxCacheSizeBytes = 1).save(data, bounds)
        assertEquals(CacheWriteStatus.SKIPPED, result.status)
        assertNotNull(result.detail)
        assertTrue(directory.listFiles()!!.isEmpty())
    }
}
