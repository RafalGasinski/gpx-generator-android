package pl.example.gpxgenerator.network

import pl.example.gpxgenerator.memory.RoutingMemoryException
import java.io.File
import java.util.concurrent.TimeUnit

/** Measured disk cache; no Android, networking or routing. */
internal class OverpassDiskCache(
    private val cacheDir: File,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
    private val maxCacheSizeBytes: Long = 50 * 1024 * 1024L,
    private val allowEmpty: Boolean = false
) : RoadDataCache {
    init { require(maxCacheSizeBytes > 0) }
    companion object {
        private const val MAX_CACHE_AGE_DAYS = 14L
    }

    fun clear(): Result<Unit> = runCatching {
        if (cacheDir.exists() && !cacheDir.deleteRecursively()) {
            throw java.io.IOException("Nie udało się usunąć wszystkich plików cache")
        }
    }

    override fun lookup(bounds: RoadBounds): CacheLookupResult {
        val startedAt = nowMs()
        var cleanupMs = 0L
        var readMs = 0L
        var metadataReadMs = 0L
        var metadataFilesRead = 0
        var filesFound = 0
        var filesRead = 0
        var readFileBytes = 0L
        var invalidFiles = 0
        var errors = 0
        var detail: String? = null

        fun result(data: CachedRoadData? = null) = CacheLookupResult(data, CacheLookupStats(
            nowMs() - startedAt, cleanupMs, readMs, filesFound, filesRead, readFileBytes,
            data != null, invalidFiles, errors, detail, metadataFilesRead, metadataReadMs
        ))

        try {
            if (!cacheDir.exists()) return result()
            val cleanupStartedAt = nowMs()
            try { cleanExpiredAndExcessCache(cacheDir) }
            finally { cleanupMs = nowMs() - cleanupStartedAt }
            val files = cacheDir.listFiles { _, name -> name.endsWith(".json") }
                ?: throw java.io.IOException("Nie można odczytać katalogu cache")
            filesFound = files.size
            val candidates = ArrayList<Pair<File, RoadBounds>>()
            for (file in files) {
                metadataFilesRead++
                val metadataStartedAt = nowMs()
                val storedBounds = try {
                    OverpassCacheCodec.readBounds(file)
                } catch (e: Exception) {
                    if (e is RoutingMemoryException) throw e
                    errors++
                    detail = errorDescription(e)
                    continue
                } finally { metadataReadMs += nowMs() - metadataStartedAt }
                if (storedBounds == null) {
                    invalidFiles++
                    file.delete()
                } else if (storedBounds.contains(bounds)) {
                    candidates.add(file to storedBounds)
                }
            }
            // Avoid loading an unnecessarily large enclosing graph when a closer match exists.
            candidates.sortBy { it.second.approximateAreaKm2 }
            for ((file, _) in candidates) {
                filesRead++
                readFileBytes += file.length()
                val readStartedAt = nowMs()
                val cached = try {
                    OverpassCacheCodec.readCacheFile(file)
                } catch (e: Exception) {
                    if (e is RoutingMemoryException) throw e
                    errors++
                    detail = errorDescription(e)
                    continue
                } finally { readMs += nowMs() - readStartedAt }
                if (cached == null || (!allowEmpty && (cached.data.ways.isEmpty() || cached.data.nodes.isEmpty()))) {
                    invalidFiles++
                    file.delete()
                } else if (RoadBounds(cached.minLat, cached.minLon, cached.maxLat, cached.maxLon).contains(bounds)) {
                    return result(cached)
                }
            }
        } catch (e: Exception) {
            if (e is RoutingMemoryException) throw e
            errors++
            detail = errorDescription(e)
        }
        return result()
    }

    override fun save(data: OverpassResponseData, bounds: RoadBounds): CacheWriteStats {
        val startedAt = nowMs()
        if (!allowEmpty && (data.ways.isEmpty() || data.nodes.isEmpty())) {
            return CacheWriteStats(nowMs() - startedAt, 0, 0, 0, CacheWriteStatus.SKIPPED)
        }
        var cleanupMs = 0L
        var writeMs = 0L
        var file: File? = null
        return try {
            cacheDir.mkdirs()
            val cleanupStartedAt = nowMs()
            try { cleanExpiredAndExcessCache(cacheDir) }
            finally { cleanupMs = nowMs() - cleanupStartedAt }
            val key = listOf(bounds.minLat, bounds.minLon, bounds.maxLat, bounds.maxLon).joinToString(",")
            val digest = java.security.MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
            val fileName = "bbox_" + digest.joinToString("") {
                (it.toInt() and 0xff).toString(16).padStart(2, '0')
            } + ".json"
            val target = File(cacheDir, fileName)
            file = target
            val writeStartedAt = nowMs()
            try {
                OverpassCacheCodec.writeCacheFile(target, data,
                    bounds.minLat, bounds.minLon, bounds.maxLat, bounds.maxLon)
            } finally { writeMs = nowMs() - writeStartedAt }
            val writtenBytes = target.length()
            if (writtenBytes > maxCacheSizeBytes) {
                target.delete()
                return CacheWriteStats(nowMs() - startedAt, cleanupMs, writeMs, 0,
                    CacheWriteStatus.SKIPPED, "Fragment przekracza limit cache: $writtenBytes B > $maxCacheSizeBytes B")
            }
            val pruneStartedAt = nowMs()
            try { cleanExpiredAndExcessCache(cacheDir, protectedFile = target) }
            finally { cleanupMs += nowMs() - pruneStartedAt }
            CacheWriteStats(nowMs() - startedAt, cleanupMs, writeMs, target.length(), CacheWriteStatus.WRITTEN)
        } catch (e: Exception) {
            if (e is RoutingMemoryException) throw e
            CacheWriteStats(nowMs() - startedAt, cleanupMs, writeMs, file?.length() ?: 0,
                CacheWriteStatus.FAILED, errorDescription(e))
        }
    }

    private fun errorDescription(e: Exception): String =
        "${e.javaClass.simpleName}: ${e.message}".replace('\n', ' ').replace('\r', ' ').take(240)

    private fun cleanExpiredAndExcessCache(cacheDir: File, protectedFile: File? = null) {
        val files = cacheDir.listFiles { _, name -> name.endsWith(".json") } ?: return
        val now = System.currentTimeMillis()
        val maxAgeMillis = TimeUnit.DAYS.toMillis(MAX_CACHE_AGE_DAYS)

        var totalSize = 0L
        val sortedFiles = files.sortedBy { it.lastModified() }

        for (file in sortedFiles) {
            val fileAge = now - file.lastModified()
            if (fileAge <= maxAgeMillis || !file.delete()) {
                totalSize += file.length()
            }
        }

        if (totalSize > maxCacheSizeBytes) {
            for (file in sortedFiles) {
                if (file != protectedFile && file.exists()) {
                    val size = file.length()
                    if (file.delete()) totalSize -= size
                    val targetSize = if (protectedFile != null) maxCacheSizeBytes else (maxCacheSizeBytes * 0.7).toLong()
                    if (totalSize <= targetSize) break
                }
            }
        }
    }
}
