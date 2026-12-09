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

/** Serves one GPX to the selected website in the browser on this device. */
internal object BrowserGpxTransfer {
    suspend fun deliver(target: WebGpxTarget, gpx: ByteArray, timeoutMs: Long = 120_000,
                        launchEditor: suspend (String) -> Unit): Boolean =
        withContext(Dispatchers.IO) {
            ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).use { server ->
                val path = "/${UUID.randomUUID()}/trasa_motocyklowa.gpx"
                val file = "http://127.0.0.1:${server.localPort}$path"
                launchEditor(target.importUrl(file))
                withTimeoutOrNull(timeoutMs) { serve(server, path, gpx, target.origin) } ?: false
            }
        }

    private suspend fun serve(server: ServerSocket, path: String, gpx: ByteArray, origin: String): Boolean =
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
                            result.isActive && respond(socket, path, gpx, origin)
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

    private fun respond(socket: Socket, path: String, gpx: ByteArray, origin: String): Boolean {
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
        val allowed = request.size == 3 && request[1] == path &&
            origins.singleOrNull()?.substringAfter(':')?.trim() == origin
        val method = request.firstOrNull()
        val output = socket.getOutputStream()
        if (!allowed || method !in setOf("GET", "HEAD", "OPTIONS")) {
            output.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            return false
        }
        val get = method == "GET"
        val preflight = method == "OPTIONS"
        val status = if (preflight) "204 No Content" else "200 OK"
        val response = "HTTP/1.1 $status\r\nAccess-Control-Allow-Origin: $origin\r\n" +
            "Access-Control-Allow-Methods: GET, HEAD, OPTIONS\r\nAccess-Control-Allow-Private-Network: true\r\n" +
            "Content-Type: application/gpx+xml\r\nContent-Length: ${if (preflight) 0 else gpx.size}\r\n" +
            "Cache-Control: no-store\r\nConnection: close\r\n\r\n"
        output.write(response.toByteArray(Charsets.US_ASCII))
        if (get) output.write(gpx)
        output.flush()
        return get
    }
}
