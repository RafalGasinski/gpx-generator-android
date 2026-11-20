package pl.example.gpxgenerator.network

import android.content.Context
import java.io.File

data class CachedRoadData(
    val data: OverpassResponseData,
    val minLat: Double,
    val minLon: Double,
    val maxLat: Double,
    val maxLon: Double,
    val timestamp: Long
)

/** Android adapter for the instrumented disk cache. */
object OverpassCacheManager {
    private const val CACHE_DIR_NAME = "overpass_cache"
    private const val PART_CACHE_DIR_NAME = "overpass_parts_v1"

    fun clearAllCache(context: Context): Result<Unit> = runCatching {
        legacyCache(context).clear().getOrThrow()
        partCache(context).clear().getOrThrow()
    }

    internal fun legacyCache(context: Context): OverpassDiskCache =
        OverpassDiskCache(File(context.cacheDir, CACHE_DIR_NAME))

    internal fun partCache(context: Context): OverpassDiskCache =
        OverpassDiskCache(File(context.cacheDir, PART_CACHE_DIR_NAME),
            maxCacheSizeBytes = 128 * 1024 * 1024L, allowEmpty = true)
}
