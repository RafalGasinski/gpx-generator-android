package pl.example.gpxgenerator.routing

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal enum class WebGpxTarget(val label: String, val origin: String) {
    STUDIO("gpx.studio", "https://gpx.studio"),
    MAPY("Mapy.com", "https://mapy.com");

    fun importUrl(file: String): String = when (this) {
        STUDIO -> "$origin/app?files=" + URLEncoder.encode("[\"$file\"]", "UTF-8")
        MAPY -> "$origin/fnc/v1/gpx?url=" + URLEncoder.encode(file, "UTF-8")
    }
}

internal data class BrowserTransferResult(val delivered: Boolean, val lastRequest: String?)

/** Serves one GPX on loopback while the user is importing it into a web editor. */
internal object BrowserGpxTransfer {
    suspend fun deliver(target: WebGpxTarget, gpx: ByteArray, timeoutMs: Long = 120_000,
                        launchEditor: suspend (String) -> Unit): BrowserTransferResult =
        withContext(Dispatchers.IO) {
            ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).use { server ->
                val path = "/${UUID.randomUUID()}/trasa_motocyklowa.gpx"
                val file = "http://127.0.0.1:${server.localPort}$path"
                launchEditor(target.importUrl(file))
                var lastRequest: String? = null
                val delivered = withTimeoutOrNull(timeoutMs) {
                    serve(server, path, gpx, target) { lastRequest = it }
                } ?: false
                BrowserTransferResult(delivered, lastRequest)
            }
        }

    private suspend fun serve(server: ServerSocket, path: String, gpx: ByteArray, target: WebGpxTarget,
                              reportRequest: (String) -> Unit): Boolean =
        suspendCancellableCoroutine { result ->
            val active = AtomicReference<Socket?>()
            result.invokeOnCancellation {
                server.close()
                active.get()?.close()
            }
            try {
                while (result.isActive) {
                    val delivered = server.accept().use { socket ->
                        active.set(socket)
                        try {
                            result.isActive && respond(socket, path, gpx, target, reportRequest)
                        } catch (_: IOException) {
                            false // A disconnected or speculative connection must not consume the file.
                        } finally {
                            active.set(null)
                        }
                    }
                    if (delivered) {
                        result.resume(true)
                        break
                    }
                }
            } catch (e: IOException) {
                if (result.isActive) result.resumeWithException(e)
            }
        }

    private fun respond(socket: Socket, path: String, gpx: ByteArray, target: WebGpxTarget,
                              reportRequest: (String) -> Unit): Boolean {
        socket.soTimeout = 2_000
        val input = socket.getInputStream().buffered()
        val headers = ByteArrayOutputStream()
        var tail = 0
        while (tail != 0x0d0a0d0a) {
            val byte = input.read()
            if (byte < 0 || headers.size() >= 8192) return false
            headers.write(byte)
            tail = (tail shl 8) or byte
        }
        val lines = headers.toString("US-ASCII").split("\r\n")
        val request = lines.first().split(' ')
        val origins = lines.drop(1).filter { it.substringBefore(':').equals("Origin", ignoreCase = true) }
        val method = request.firstOrNull()
        val knownPath = request.size == 3 && request[1] == path
        val validOrigin = origins.singleOrNull()?.substringAfter(':')?.trim() == target.origin
        val readWithoutOrigin = target == WebGpxTarget.MAPY && origins.isEmpty() && (method == "GET" || method == "HEAD")
        val allowedMethod = method in setOf("GET", "HEAD", "OPTIONS")
        if (knownPath) {
            val originInfo = when {
                origins.isEmpty() -> "bez Origin"
                validOrigin -> "z Origin ${target.label}"
                else -> "z nieprawidłowym Origin"
            }
            reportRequest("${if (allowedMethod) method else "inna metoda"} $originInfo")
        }
        val output = socket.getOutputStream()
        if (!knownPath || !allowedMethod || !(validOrigin || readWithoutOrigin)) {
            output.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            return false
        }
        val get = method == "GET"
        val preflight = method == "OPTIONS"
        val status = if (preflight) "204 No Content" else "200 OK"
        val response = "HTTP/1.1 $status\r\nAccess-Control-Allow-Origin: ${target.origin}\r\n" +
            "Access-Control-Allow-Methods: GET, HEAD, OPTIONS\r\nAccess-Control-Allow-Private-Network: true\r\n" +
            "Content-Type: application/gpx+xml\r\nContent-Length: ${if (preflight) 0 else gpx.size}\r\n" +
            "Cache-Control: no-store\r\nConnection: close\r\n\r\n"
        output.write(response.toByteArray(Charsets.US_ASCII))
        if (get) output.write(gpx)
        output.flush()
        return get
    }
}
