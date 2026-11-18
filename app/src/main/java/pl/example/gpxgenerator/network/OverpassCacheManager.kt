package pl.example.gpxgenerator.network

import android.content.Context
import java.io.File
import java.util.concurrent.TimeUnit

data class CachedRoadData(
    val data: OverpassResponseData,
    val minLat: Double,
    val minLon: Double,
    val maxLat: Double,
    val maxLon: Double,
    val timestamp: Long
)

object OverpassCacheManager {

    private const val CACHE_DIR_NAME = "overpass_cache"
    private const val MAX_CACHE_AGE_DAYS = 14L
    private const val MAX_CACHE_SIZE_BYTES = 50 * 1024 * 1024L // 50 MB

    fun clearAllCache(context: Context) {
        runCatching {
            File(context.cacheDir, CACHE_DIR_NAME).deleteRecursively()
        }
    }

    fun getCachedData(
        context: Context,
        minLat: Double,
        minLon: Double,
        maxLat: Double,
        maxLon: Double
    ): CachedRoadData? {
        val cacheDir = File(context.cacheDir, CACHE_DIR_NAME)
        if (!cacheDir.exists()) return null

        cleanExpiredAndExcessCache(cacheDir)

        val files = cacheDir.listFiles { _, name -> name.endsWith(".json") } ?: return null
        val maxAgeMillis = TimeUnit.DAYS.toMillis(MAX_CACHE_AGE_DAYS)
        val now = System.currentTimeMillis()

        for (file in files) {
            val fileAge = now - file.lastModified()
            if (fileAge > maxAgeMillis) {
                file.delete()
                continue
            }

            runCatching {
                val cached = OverpassCacheCodec.readCacheFile(file)
                if (cached == null) {
                    // Older formats lost direction or access tags; refetch rather than assume permission.
                    file.delete()
                } else {
                    if (cached.data.ways.isEmpty() || cached.data.nodes.isEmpty()) {
                        file.delete()
                    } else if (cached.minLat <= minLat && cached.maxLat >= maxLat &&
                        cached.minLon <= minLon && cached.maxLon >= maxLon
                    ) {
                        return cached
                    }
                }
            }
        }
        return null
    }

    fun saveToCache(
        context: Context,
        data: OverpassResponseData,
        minLat: Double,
        minLon: Double,
        maxLat: Double,
        maxLon: Double
    ) {
        if (data.ways.isEmpty() || data.nodes.isEmpty()) return

        runCatching {
            val cacheDir = File(context.cacheDir, CACHE_DIR_NAME).apply { mkdirs() }
            cleanExpiredAndExcessCache(cacheDir)

            val fileName = "bbox_%.2f_%.2f_%.2f_%.2f.json".format(minLat, minLon, maxLat, maxLon)
                .replace(",", ".")
            val file = File(cacheDir, fileName)

            OverpassCacheCodec.writeCacheFile(file, data, minLat, minLon, maxLat, maxLon)
        }
    }

    private fun cleanExpiredAndExcessCache(cacheDir: File) {
        val files = cacheDir.listFiles { _, name -> name.endsWith(".json") } ?: return
        val now = System.currentTimeMillis()
        val maxAgeMillis = TimeUnit.DAYS.toMillis(MAX_CACHE_AGE_DAYS)

        var totalSize = 0L
        val sortedFiles = files.sortedBy { it.lastModified() }

        for (file in sortedFiles) {
            val fileAge = now - file.lastModified()
            if (fileAge > maxAgeMillis) {
                file.delete()
            } else {
                totalSize += file.length()
            }
        }

        if (totalSize > MAX_CACHE_SIZE_BYTES) {
            for (file in sortedFiles) {
                if (file.exists()) {
                    totalSize -= file.length()
                    file.delete()
                    if (totalSize <= MAX_CACHE_SIZE_BYTES * 0.7) break
                }
            }
        }
    }
}
