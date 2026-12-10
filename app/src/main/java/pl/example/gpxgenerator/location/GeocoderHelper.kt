package pl.example.gpxgenerator.location

import android.content.Context
import android.location.Geocoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import pl.example.gpxgenerator.borders.SchengenBorderPolicy
import pl.example.gpxgenerator.model.GeoPoint
import java.util.Locale
import java.util.concurrent.TimeUnit

data class SearchResultAddress(val displayName: String, val point: GeoPoint)

object GeocoderHelper {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    suspend fun findSettlements(context: Context, query: String): List<SearchResultAddress> =
        withContext(Dispatchers.IO) { SettlementIndex.open(context)?.search(query).orEmpty() }

    suspend fun findWithAndroid(context: Context, query: String): List<SearchResultAddress> = withContext(Dispatchers.IO) {
        findWithAndroid(context, query, SettlementIndex.open(context)?.coverage ?: SettlementIndex.defaultCoverage)
    }

    private suspend fun findWithAndroid(context: Context, query: String, coverage: PlaceCoverage): List<SearchResultAddress> =
        runInterruptible(Dispatchers.IO) {
            if (!Geocoder.isPresent()) return@runInterruptible emptyList()
            val bounds = coverage.bounds
            try {
                @Suppress("DEPRECATION")
                val addresses = Geocoder(context, Locale.getDefault()).getFromLocationName(query.trim(), 10,
                    bounds.minLat, bounds.minLon, bounds.maxLat, bounds.maxLon)
                addresses.orEmpty().mapNotNull { address ->
                    val name = address.getAddressLine(0) ?: address.locality ?: address.featureName
                    if (name.isNullOrBlank() || !address.hasLatitude() || !address.hasLongitude()) return@mapNotNull null
                    val point = GeoPoint(address.latitude, address.longitude)
                    if (coverage.accepts(address.countryCode, point)) SearchResultAddress(name, point) else null
                }.distinct().take(PLACE_LIMIT)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
        }

    suspend fun findAddress(context: Context, query: String): List<SearchResultAddress> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()
        val index = SettlementIndex.open(context)
        val coverage = index?.coverage ?: SettlementIndex.defaultCoverage
        val local = index?.search(trimmed).orEmpty()
        val native = findWithAndroid(context, trimmed, coverage)
        if (native.isNotEmpty()) return@withContext mergePlaceResults(native, local)
        if (local.isNotEmpty()) return@withContext local

        // Nominatim is used only for a submitted search, never while typing.
        val bounds = coverage.bounds
        val url = "https://nominatim.openstreetmap.org/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", trimmed)
            .addQueryParameter("format", "json")
            .addQueryParameter("limit", PLACE_LIMIT.toString())
            .addQueryParameter("viewbox", "${bounds.minLon},${bounds.maxLat},${bounds.maxLon},${bounds.minLat}")
            .addQueryParameter("bounded", "1")
            .addQueryParameter("countrycodes", SchengenBorderPolicy.SUPPORTED_COUNTRIES.joinToString(",").lowercase(Locale.ROOT))
            .addQueryParameter("addressdetails", "1").build()
        val request = Request.Builder().url(url).header("User-Agent", "GPXGeneratorAndroid/1.0").build()
        try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use emptyList()
                val items = JSONArray(response.body?.string().orEmpty())
                buildList {
                    for (i in 0 until items.length()) {
                        val item = items.getJSONObject(i)
                        val point = GeoPoint(item.optDouble("lat"), item.optDouble("lon"))
                        val country = item.optJSONObject("address")?.optString("country_code")
                        val name = item.optString("display_name")
                        if (name.isNotBlank() && coverage.accepts(country, point)) add(SearchResultAddress(name, point))
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }
}
