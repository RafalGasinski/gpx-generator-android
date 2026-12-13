package pl.example.gpxgenerator.routing

import com.google.gson.JsonParser
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class GpxTransferConnection(val endpoint: String, val uploadToken: String) {
    fun baseUrl(): HttpUrl = endpoint.trimEnd('/').toHttpUrl().also {
        require(it.isHttps && it.username.isEmpty() && it.password.isEmpty() && it.query == null &&
            it.fragment == null && it.encodedPath == "/") { "Wpisz główny adres HTTPS usługi GPX." }
        require(uploadToken.length in 32..2048 && Regex("[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+").matches(uploadToken)) {
            "Wpisz kod dostępu do testowej usługi GPX."
        }
    }
}

internal data class UploadedGpx(val url: String, val expiresAt: Long)

/** No R2 credentials. The caller supplies an expiring upload-only tester capability. */
internal class RemoteGpxTransfer(private val client: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS).writeTimeout(30, TimeUnit.SECONDS)
    .readTimeout(30, TimeUnit.SECONDS).callTimeout(45, TimeUnit.SECONDS)
    .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build()) {

    suspend fun upload(connection: GpxTransferConnection, bytes: ByteArray, now: Long = System.currentTimeMillis()): UploadedGpx {
        require(bytes.isNotEmpty() && bytes.size <= MAX_BYTES) { "GPX jest pusty lub przekracza 5 MiB." }
        val base = connection.baseUrl()
        val request = Request.Builder().url(base.newBuilder().addPathSegments("v1/transfers").build())
            .header("Authorization", "Bearer ${connection.uploadToken}")
            .post(bytes.toRequestBody("application/gpx+xml".toMediaType())).build()
        val raw = execute(request)
        try {
            val json = JsonParser.parseString(raw).asJsonObject
            val url = json.get("url").asString.toHttpUrl()
            val expires = json.get("expiresAt").asLong
            if (url.scheme != base.scheme || url.host != base.host || url.port != base.port ||
                url.username.isNotEmpty() || url.password.isNotEmpty() || url.query != null || url.fragment != null ||
                !Regex("/files/[a-f0-9-]{36}\\.gpx").matches(url.encodedPath) ||
                expires <= now || expires - now > 15 * 60_000) throw IOException("Nieprawidłowa odpowiedź usługi GPX.")
            return UploadedGpx(url.toString(), expires)
        } catch (_: Exception) {
            throw IOException("Nieprawidłowa odpowiedź usługi GPX.")
        }
    }

    suspend fun remove(connection: GpxTransferConnection, transfer: UploadedGpx) {
        val base = connection.baseUrl()
        val url = transfer.url.toHttpUrl()
        require(url.scheme == base.scheme && url.host == base.host && url.port == base.port &&
            url.username.isEmpty() && url.password.isEmpty() && url.query == null && url.fragment == null &&
            Regex("/files/[a-f0-9-]{36}\\.gpx").matches(url.encodedPath))
        execute(Request.Builder().url(url).header("Authorization", "Bearer ${connection.uploadToken}").delete().build())
    }

    private suspend fun execute(request: Request): String = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(IOException("Brak połączenia z usługą GPX."))
            }
            override fun onResponse(call: Call, response: Response) {
                try {
                    val text = response.use {
                        if (!it.isSuccessful) throw IOException(when (it.code) {
                            401 -> "Kod dostępu wygasł lub jest nieprawidłowy."
                            413 -> "GPX przekracza limit usługi (5 MiB)."
                            429 -> "Zbyt wiele prób. Spróbuj ponownie za minutę."
                            else -> "Usługa GPX zwróciła błąd HTTP ${it.code}."
                        })
                        val output = ByteArrayOutputStream()
                        it.body?.byteStream()?.use { input ->
                            val buffer = ByteArray(4096)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                if (output.size() + count > 16_384) throw IOException("Zbyt duża odpowiedź usługi GPX.")
                                output.write(buffer, 0, count)
                            }
                        }
                        output.toString("UTF-8")
                    }
                    if (continuation.isActive) continuation.resume(text)
                } catch (e: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }
            }
        })
    }

    companion object { const val MAX_BYTES = 5 * 1024 * 1024 }
}
