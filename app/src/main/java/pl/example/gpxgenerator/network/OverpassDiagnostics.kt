package pl.example.gpxgenerator.network

import pl.example.gpxgenerator.model.GeoPoint
import java.io.IOException
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

data class RoadBounds(val minLat: Double, val minLon: Double, val maxLat: Double, val maxLon: Double) {
    fun contains(other: RoadBounds): Boolean = minLat <= other.minLat && minLon <= other.minLon &&
        maxLat >= other.maxLat && maxLon >= other.maxLon
    val approximateAreaKm2: Double get() = (maxLat - minLat) * (maxLon - minLon) *
        111.139 * 111.139 * cos(Math.toRadians((minLat + maxLat) / 2))

    fun describe(): String = String.format(Locale.US,
        "bbox=(%.5f,%.5f,%.5f,%.5f), około %.0f km²", minLat, minLon, maxLat, maxLon, approximateAreaKm2)

    companion object {
        fun around(start: GeoPoint, end: GeoPoint): RoadBounds = around(listOf(start, end))

        fun around(points: List<GeoPoint>): RoadBounds {
            require(points.size >= 2) { "Trasa wymaga co najmniej dwóch punktów." }
            require(points.all { it.latitude.isFinite() && it.longitude.isFinite() &&
                it.latitude in -90.0..90.0 && it.longitude in -180.0..180.0 }) { "Nieprawidłowe współrzędne trasy." }
            val south = points.minOf { it.latitude }; val north = points.maxOf { it.latitude }
            val west = points.minOf { it.longitude }; val east = points.maxOf { it.longitude }
            val latMargin = max(0.03, (north - south) * 0.12)
            val lonMargin = max(0.03, (east - west) * 0.12)
            return RoadBounds(south - latMargin, west - lonMargin, north + latMargin, east + lonMargin)
        }
    }
}

enum class OverpassFailure { HTTP, TIMEOUT, NETWORK, INVALID_RESPONSE, SERVER_REMARK, INCOMPLETE_DATA }

data class OverpassAttempt(
    val endpoint: String,
    val elapsedMs: Long,
    val httpCode: Int?,
    val receivedBytes: Long,
    val decodedBytes: Long,
    val nodeCount: Int?,
    val wayCount: Int?,
    val failure: OverpassFailure? = null,
    val detail: String? = null,
    val headersMs: Long? = null,
    val bodyReadMs: Long? = null,
    /** Wall time outside response headers and raw reads, not a CPU-only measurement. */
    val processingMs: Long? = null,
    val queryBounds: RoadBounds? = null
) {
    fun describe(): String = buildString {
        append(endpoint.removePrefix("https://").removeSuffix("/api/interpreter"))
        append(": ").append(httpCode?.let { "HTTP $it" } ?: "brak HTTP")
        append(" | ").append(elapsedMs).append(" ms | odebrano ").append(receivedBytes)
        append(" B | po rozpakowaniu ").append(decodedBytes).append(" B")
        if (nodeCount != null) append(" | węzły ").append(nodeCount).append(", drogi ").append(wayCount)
        failure?.let { append(" | ").append(it.name) }
        detail?.let { append(" | ").append(it.replace('\n', ' ').replace('\r', ' ').take(240)) }
        headersMs?.let {
            append("\n  Do nagłówków HTTP: ").append(it).append(" ms")
            append(" | odczyt treści: ").append(bodyReadMs ?: 0).append(" ms")
            append(" | przetwarzanie poza odczytem: ").append(processingMs ?: 0).append(" ms")
        }
        queryBounds?.let { append("\n  ").append(it.describe()) }
    }
}

data class OverpassDiagnostics(
    val bounds: RoadBounds,
    val attempts: List<OverpassAttempt>,
    val cache: CacheDiagnostics? = null,
    val download: RoadDownloadStats? = null
) {
    val receivedBytes: Long get() = attempts.sumOf { it.receivedBytes }
    val decodedBytes: Long get() = attempts.sumOf { it.decodedBytes }
    fun describe(): String = listOfNotNull(
        bounds.describe(), download?.describe(), cache?.describe(),
        attempts.takeIf { it.isNotEmpty() }?.joinToString("\n") { it.describe() }
    ).joinToString("\n")
}

class OverpassFetchException(val diagnostics: OverpassDiagnostics, val budgetExceeded: Boolean = false) : IOException(
    "Błąd pobierania Overpass po ${diagnostics.attempts.size} próbach." +
        (if (budgetExceeded) " Wyczerpano budżet czasu." else "") + "\n${diagnostics.describe()}"
)

internal class OverpassDataException(val failure: OverpassFailure, message: String) : IOException(message)
