package pl.example.gpxgenerator.network

import java.util.Locale

data class CacheLookupStats(
    val elapsedMs: Long,
    val cleanupMs: Long,
    val readMs: Long,
    val filesFound: Int,
    val filesRead: Int,
    /** Sum of sizes of files submitted to the decoder, not the number of bytes physically read. */
    val readFileBytes: Long,
    val hit: Boolean,
    val invalidFiles: Int = 0,
    val errors: Int = 0,
    val detail: String? = null,
    val metadataFilesRead: Int = 0,
    val metadataReadMs: Long = 0
) {
    fun describe(): String = "Sprawdzenie cache: $elapsedMs ms (sprzątanie $cleanupMs ms, " +
        "odczyt i odtworzenie grafów $readMs ms); znalezione pliki (suma wyszukiwań) $filesFound, " +
        "próby odczytu $filesRead, ich łączny rozmiar $readFileBytes B; " +
        "trafienie ${if (hit) "tak" else "nie"}, niepoprawne $invalidFiles, błędy $errors" +
        "; nagłówki cache: $metadataFilesRead plików, $metadataReadMs ms" +
        (detail?.let { "; $it" } ?: "")
}

enum class CacheWriteStatus { WRITTEN, SKIPPED, FAILED }

data class CacheWriteStats(
    val elapsedMs: Long,
    val cleanupMs: Long,
    val writeMs: Long,
    val fileSizeBytes: Long,
    val status: CacheWriteStatus,
    val detail: String? = null
) {
    fun describe(): String = "Zapis cache: $elapsedMs ms (sprzątanie $cleanupMs ms, " +
        "serializacja i zapis $writeMs ms); plik $fileSizeBytes B; $status" +
        (detail?.let { "; $it" } ?: "")
}

data class CacheDiagnostics(
    val lookup: CacheLookupStats,
    val networkMs: Long,
    val write: CacheWriteStats?,
    val totalMs: Long
) {
    val otherMs: Long get() = (totalMs - lookup.elapsedMs - networkMs - (write?.elapsedMs ?: 0)).coerceAtLeast(0)

    fun summary(): String = String.format(Locale.getDefault(),
        "Przygotowanie danych: cache odczyt %.2f s | HTTP + parsowanie %.2f s | cache zapis %.2f s",
        lookup.elapsedMs / 1000.0, networkMs / 1000.0, (write?.elapsedMs ?: 0) / 1000.0)

    fun describe(): String = listOf(
        "Przygotowanie danych łącznie: $totalMs ms; pozostały narzut: $otherMs ms",
        lookup.describe(),
        "HTTP + rozpakowanie + parsowanie, wszystkie próby: $networkMs ms",
        write?.describe() ?: "Zapis cache: nie wykonywano"
    ).joinToString("\n")
}

internal data class CacheLookupResult(val data: CachedRoadData?, val stats: CacheLookupStats)

internal interface RoadDataCache {
    fun lookup(bounds: RoadBounds): CacheLookupResult
    fun save(data: OverpassResponseData, bounds: RoadBounds): CacheWriteStats
}

data class RoadDownloadStats(
    val plannedParts: Int,
    val completedParts: Int,
    val cachedParts: Int,
    val downloadedParts: Int,
    val mergeMs: Long,
    val duplicateNodes: Int = 0,
    val duplicateWays: Int = 0,
    val nodeCount: Int = 0,
    val wayCount: Int = 0
) {
    fun describe(): String = "Fragmenty obszaru: $completedParts/$plannedParts, " +
        "z cache $cachedParts, pobrane $downloadedParts; łączenie $mergeMs ms; " +
        "pominięte powtórzenia: węzły $duplicateNodes, drogi $duplicateWays; " +
        "po połączeniu: węzły $nodeCount, drogi $wayCount"
}
