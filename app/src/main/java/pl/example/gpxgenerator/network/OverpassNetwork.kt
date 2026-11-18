package pl.example.gpxgenerator.network

import okhttp3.Call
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

internal data class OverpassEndpoint(val url: String, val provider: String)

/** HTTP and parsing only. Call.Factory can be replaced with an in-memory client in JVM tests. */
internal class OverpassNetwork(
    private val callFactory: Call.Factory = defaultClient(),
    private val endpoints: List<OverpassEndpoint> = DEFAULT_ENDPOINTS,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
    private val budgetMs: Long = 120_000
) {
    init {
        require(endpoints.isNotEmpty())
        require(budgetMs > 0)
    }

    fun fetch(
        bounds: RoadBounds,
        onProgress: (String) -> Unit = {},
        onAttempt: (OverpassAttempt) -> Unit = {}
    ): OverpassResponseData {
        val attempts = mutableListOf<OverpassAttempt>()
        val rateLimitedProviders = mutableSetOf<String>()
        val startedAt = nowMs()
        onProgress(bounds.describe())

        for ((index, endpoint) in endpoints.withIndex()) {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Przerwano pobieranie Overpass")
            if (endpoint.provider in rateLimitedProviders) continue
            val remainingMs = budgetMs - (nowMs() - startedAt)
            if (remainingMs <= 0) break
            val attemptStartedAt = nowMs()
            var status: Int? = null
            var received: CountingInputStream? = null
            var decoded: CountingInputStream? = null
            var data: OverpassResponseData? = null
            var failure: OverpassFailure? = null
            var detail: String? = null

            onProgress("Próba ${index + 1}/${endpoints.size}: ${endpoint.url}")
            val request = Request.Builder().url(endpoint.url)
                .post(FormBody.Builder().add("data", query(bounds)).build())
                .header("User-Agent", "GPXGeneratorAndroid/1.0")
                .header("Accept", "application/json")
                // Explicit encoding disables OkHttp's transparent decompression, so both sizes are measured.
                .header("Accept-Encoding", "gzip")
                .build()
            val call = callFactory.newCall(request)
            call.timeout().timeout(minOf(60_000, remainingMs), TimeUnit.MILLISECONDS)
            try {
                call.execute().use { response ->
                    status = response.code
                    if (status == 429) rateLimitedProviders.add(endpoint.provider)
                    val body = response.body ?: throw OverpassDataException(
                        OverpassFailure.INVALID_RESPONSE, "Pusta treść odpowiedzi HTTP")
                    val raw = CountingInputStream(body.byteStream())
                    received = raw
                    try {
                        val stream = when (response.header("Content-Encoding")?.lowercase()) {
                            null, "identity" -> raw
                            "gzip" -> GZIPInputStream(raw)
                            else -> throw OverpassDataException(OverpassFailure.INVALID_RESPONSE, "Nieobsługiwane Content-Encoding")
                        }
                        val json = CountingInputStream(stream)
                        decoded = json
                        if (response.isSuccessful) {
                            onProgress("HTTP ${response.code}: odczyt i walidacja danych z ${endpoint.url}")
                            data = OverpassParser.parse(InputStreamReader(json, Charsets.UTF_8))
                        } else {
                            failure = OverpassFailure.HTTP
                            // Error pages can be large; retain a bounded sample, not the full document.
                            detail = InputStreamReader(json, Charsets.UTF_8).use { reader ->
                                val sample = CharArray(512)
                                val count = reader.read(sample)
                                if (count > 0) String(sample, 0, count) else response.message
                            }
                        }
                    } catch (e: Exception) {
                        if (e is java.util.concurrent.CancellationException || Thread.currentThread().isInterrupted) throw e
                        // Preserve the HTTP status as the primary cause even for a broken gzip error page.
                        if (!response.isSuccessful) {
                            failure = OverpassFailure.HTTP
                            detail = "${response.message}: ${e.message}"
                        } else throw e
                    }
                }
            } catch (e: Exception) {
                if (e is java.util.concurrent.CancellationException || Thread.currentThread().isInterrupted ||
                    (call.isCanceled() && e !is InterruptedIOException)) throw e
                failure = when (e) {
                    is OverpassDataException -> e.failure
                    is InterruptedIOException -> OverpassFailure.TIMEOUT
                    is EOFException, is IllegalStateException, is java.util.zip.ZipException,
                    is com.google.gson.stream.MalformedJsonException -> OverpassFailure.INVALID_RESPONSE
                    is IOException -> OverpassFailure.NETWORK
                    else -> OverpassFailure.INVALID_RESPONSE
                }
                detail = e.message ?: e.javaClass.simpleName
            }
            val attempt = OverpassAttempt(endpoint.url, nowMs() - attemptStartedAt, status,
                received?.count ?: 0, decoded?.count ?: 0, data?.nodes?.size, data?.ways?.size,
                failure, detail?.replace('\n', ' ')?.replace('\r', ' ')?.take(240))
            attempts.add(attempt)
            onAttempt(attempt)
            onProgress(attempt.describe())
            if (failure == null && data != null) {
                val diagnostics = OverpassDiagnostics(bounds, attempts.toList())
                return data!!.copy(payloadSizeBytes = diagnostics.receivedBytes, diagnostics = diagnostics)
            }
            // A syntax error will not be fixed by sending the same query to another server.
            if (status == 400) break
        }
        throw OverpassFetchException(OverpassDiagnostics(bounds, attempts.toList()), nowMs() - startedAt >= budgetMs)
    }

    private class CountingInputStream(private val delegate: InputStream) : InputStream() {
        var count: Long = 0
            private set
        override fun read(): Int = delegate.read().also { if (it >= 0) count++ }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            delegate.read(buffer, offset, length).also { if (it > 0) count += it }
        override fun close() = delegate.close()
    }

    companion object {
        // z is preferred based on local manual tests. z and the general .de hostname share a provider.
        val DEFAULT_ENDPOINTS = listOf(
            OverpassEndpoint("https://z.overpass-api.de/api/interpreter", "overpass-api.de"),
            OverpassEndpoint("https://overpass.private.coffee/api/interpreter", "private.coffee"),
            OverpassEndpoint("https://overpass-api.de/api/interpreter", "overpass-api.de")
        )

        private fun defaultClient() = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .callTimeout(60, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .followRedirects(false)
            .build()

        private fun query(b: RoadBounds) = """
            [out:json][timeout:25];
            (
              way["highway"~"secondary|secondary_link|tertiary|tertiary_link|unclassified|residential|track|living_street"](${b.minLat},${b.minLon},${b.maxLat},${b.maxLon});
            );
            out body;
            >;
            out skel qt;
        """.trimIndent()
    }
}
