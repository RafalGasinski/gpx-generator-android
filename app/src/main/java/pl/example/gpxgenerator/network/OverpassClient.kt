package pl.example.gpxgenerator.network

import android.content.Context
import android.util.Log
import pl.example.gpxgenerator.BuildConfig
import pl.example.gpxgenerator.model.GeoPoint

/** Android adapters only; the download/cache orchestration is tested on the JVM. */
object OverpassClient {
    private val network = OverpassNetwork(
        endpoints = OverpassNetwork.endpointsForTesting(BuildConfig.OVERPASS_CH_API_KEY))

    fun fetchRoadsInBoundingBox(
        context: Context,
        start: GeoPoint,
        end: GeoPoint,
        onProgress: (String) -> Unit = {}
    ): OverpassResponseData = fetchRoadsInBoundingBox(context, RoadBounds.around(start, end), onProgress)

    fun fetchRoadsInBoundingBox(context: Context, bounds: RoadBounds,
        onProgress: (String) -> Unit = {}): OverpassResponseData {
        val downloader = RoadDataDownloader(network,
            partCache = OverpassCacheManager.partCache(context),
            legacyCache = OverpassCacheManager.legacyCache(context))
        Log.i("Overpass", bounds.describe())
        try {
            val data = downloader.fetch(bounds, onProgress) { Log.i("Overpass", it.describe()) }
            Log.i("Overpass", requireNotNull(data.diagnostics).describe())
            return data
        } catch (e: OverpassFetchException) {
            Log.i("Overpass", e.diagnostics.describe())
            throw e
        }
    }
}
