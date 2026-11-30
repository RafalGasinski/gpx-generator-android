package pl.example.gpxgenerator.network

import pl.example.gpxgenerator.memory.RouteMemoryBudget
import pl.example.gpxgenerator.model.GeoPoint
import java.io.InterruptedIOException

/** Sequential bounded queries, durable partial progress, and one merged graph for the unchanged router. */
internal class RoadDataDownloader(
    private val network: OverpassNetwork,
    private val partCache: RoadDataCache,
    private val legacyCache: RoadDataCache? = null,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
    private val budgetMs: Long = 120_000
) {
    init { require(budgetMs > 0) }

    fun fetch(
        bounds: RoadBounds,
        onProgress: (String) -> Unit = {},
        onAttempt: (OverpassAttempt) -> Unit = {}
    ): OverpassResponseData {
        val startedAt = nowMs()
        var lookupStats = CacheLookupStats(0, 0, 0, 0, 0, 0, false)
        var writeStats: CacheWriteStats? = null
        var networkMs = 0L
        var mergeMs = 0L
        var completed = 0
        var cached = 0
        var downloaded = 0
        var duplicateNodes = 0
        var duplicateWays = 0
        val attempts = mutableListOf<OverpassAttempt>()
        val excludedProviders = mutableSetOf<String>()
        var preferredEndpoint: String? = null

        onProgress("Sprawdzanie cache całego obszaru...")
        legacyCache?.lookup(bounds)?.let { result ->
            lookupStats = lookupStats.plus(result.stats)
            result.data?.let { entry ->
                return entry.data.copy(fromCache = true, payloadSizeBytes = 0,
                    diagnostics = OverpassDiagnostics(bounds, emptyList(),
                        CacheDiagnostics(lookupStats.copy(hit = true), 0, null, nowMs() - startedAt),
                        RoadDownloadStats(1, 1, 1, 0, 0,
                            nodeCount = entry.data.nodes.size, wayCount = entry.data.ways.size)))
            }
        }

        val parts = RoadRegionPlanner.plan(bounds)
        val nodes = HashMap<Long, GeoPoint>()
        val ways = LinkedHashMap<Long, OsmWay>()
        fun diagnostics() = OverpassDiagnostics(bounds, attempts.toList(),
            CacheDiagnostics(lookupStats.copy(hit = completed == parts.size && downloaded == 0),
                networkMs, writeStats, nowMs() - startedAt),
            RoadDownloadStats(parts.size, completed, cached, downloaded, mergeMs, duplicateNodes, duplicateWays,
                nodes.size, ways.size))
        fun record(newAttempts: List<OverpassAttempt>) {
            attempts.addAll(newAttempts)
            for (attempt in newAttempts) {
                if (attempt.httpCode == 429) network.providerFor(attempt.endpoint)?.let { excludedProviders.add(it) }
            }
        }

        for ((index, part) in parts.withIndex()) {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Przerwano pobieranie dróg")
            onProgress("Fragment ${index + 1}/${parts.size}: sprawdzanie cache (${part.approximateAreaKm2.toInt()} km²)...")
            val lookup = partCache.lookup(part)
            lookupStats = lookupStats.plus(lookup.stats)
            val fromCache = lookup.data != null
            val data = if (fromCache) {
                cached++
                requireNotNull(lookup.data).data
            } else {
                val remainingMs = budgetMs - networkMs
                if (remainingMs <= 0) throw OverpassFetchException(diagnostics(), budgetExceeded = true)
                val networkStartedAt = nowMs()
                val fetched = try {
                    network.fetch(part,
                        onProgress = { onProgress("Fragment ${index + 1}/${parts.size}: $it") },
                        onAttempt = onAttempt, availableBudgetMs = remainingMs,
                        preferredEndpoint = preferredEndpoint, excludedProviders = excludedProviders)
                } catch (e: OverpassFetchException) {
                    networkMs += nowMs() - networkStartedAt
                    record(e.diagnostics.attempts)
                    throw OverpassFetchException(diagnostics(), e.budgetExceeded || networkMs >= budgetMs)
                        .apply { initCause(e) }
                }
                networkMs += nowMs() - networkStartedAt
                record(requireNotNull(fetched.diagnostics).attempts)
                preferredEndpoint = fetched.diagnostics.attempts.lastOrNull { it.failure == null }?.endpoint
                onProgress("Fragment ${index + 1}/${parts.size}: zapis cache...")
                val write = partCache.save(fetched, part)
                writeStats = writeStats?.plus(write) ?: write
                downloaded++
                fetched
            }
            RouteMemoryBudget.check("łączenie danych dróg", data.nodes.size * 48L + data.ways.size * 48L)
            val mergeStartedAt = nowMs()
            // Network data supersedes overlapping old cache. A later cache fragment never overwrites fresh data.
            var merged = 0
            for ((id, point) in data.nodes) {
                if (merged++ and 1023 == 0) RouteMemoryBudget.check("łączenie danych dróg", 256 * 1024L)
                val previous = if (fromCache) nodes.putIfAbsent(id, point) else nodes.put(id, point)
                if (previous != null) duplicateNodes++
            }
            for (way in data.ways) {
                val previous = if (fromCache) ways.putIfAbsent(way.id, way) else ways.put(way.id, way)
                if (previous != null) duplicateWays++
            }
            mergeMs += nowMs() - mergeStartedAt
            completed++
            onProgress("Gotowe fragmenty $completed/${parts.size} (z cache $cached, pobrane $downloaded)")
        }
        val resultDiagnostics = diagnostics()
        return OverpassResponseData(nodes, ways.values.toList(), fromCache = downloaded == 0,
            payloadSizeBytes = resultDiagnostics.receivedBytes, diagnostics = resultDiagnostics)
    }
}

private fun CacheLookupStats.plus(other: CacheLookupStats) = CacheLookupStats(
    elapsedMs + other.elapsedMs, cleanupMs + other.cleanupMs, readMs + other.readMs,
    filesFound + other.filesFound, filesRead + other.filesRead, readFileBytes + other.readFileBytes,
    hit || other.hit, invalidFiles + other.invalidFiles, errors + other.errors, other.detail ?: detail,
    metadataFilesRead + other.metadataFilesRead, metadataReadMs + other.metadataReadMs)

private fun CacheWriteStats.plus(other: CacheWriteStats): CacheWriteStats {
    val combinedStatus = when {
        status == CacheWriteStatus.FAILED || other.status == CacheWriteStatus.FAILED -> CacheWriteStatus.FAILED
        status == CacheWriteStatus.WRITTEN || other.status == CacheWriteStatus.WRITTEN -> CacheWriteStatus.WRITTEN
        else -> CacheWriteStatus.SKIPPED
    }
    return CacheWriteStats(elapsedMs + other.elapsedMs, cleanupMs + other.cleanupMs, writeMs + other.writeMs,
        fileSizeBytes + other.fileSizeBytes, combinedStatus, other.detail ?: detail)
}
