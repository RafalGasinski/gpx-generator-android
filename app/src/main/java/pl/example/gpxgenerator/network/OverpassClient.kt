package pl.example.gpxgenerator.network

import android.content.Context
import android.util.Log
import pl.example.gpxgenerator.model.GeoPoint

/** Android cache and logging adapter; HTTP behaviour is tested independently. */
object OverpassClient {
    private val network = OverpassNetwork()

    fun fetchRoadsInBoundingBox(
        context: Context,
        start: GeoPoint,
        end: GeoPoint,
        onProgress: (String) -> Unit = {}
    ): OverpassResponseData {
        val bounds = RoadBounds.around(start, end)
        onProgress("Sprawdzanie lokalnej pamięci podręcznej...")
        val cached = OverpassCacheManager.getCachedData(context,
            bounds.minLat, bounds.minLon, bounds.maxLat, bounds.maxLon)
        if (cached != null) {
            onProgress("Odczytano drogi z cache — bez pobierania danych Overpass.")
            return cached.data.copy(fromCache = true, payloadSizeBytes = 0,
                diagnostics = OverpassDiagnostics(bounds, emptyList()))
        }

        Log.i("Overpass", bounds.describe())
        val data = network.fetch(bounds, onProgress) { Log.i("Overpass", it.describe()) }
        // fetch returns only after parsing and validation; failed/partial responses never reach the cache.
        OverpassCacheManager.saveToCache(context, data,
            bounds.minLat, bounds.minLon, bounds.maxLat, bounds.maxLon)
        return data
    }
}
