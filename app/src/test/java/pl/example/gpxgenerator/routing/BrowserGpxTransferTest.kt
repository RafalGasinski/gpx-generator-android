package pl.example.gpxgenerator.routing

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.net.ConnectException
import java.net.Socket
import java.net.URI

class BrowserGpxTransferTest {
    private val gpx = buildString {
        append("""<gpx version="1.1" creator="test" xmlns="http://www.topografix.com/GPX/1/1"><trk><name>Pętla</name><trkseg>""")
        for (i in 1..8000) append("""<trkpt lat="0" lon="0.$i"/>""")
        append("</trkseg></trk></gpx>")
    }.toByteArray()

    private fun localFile(editor: String): URI {
        val uri = URI(editor)
        assertEquals("https://gpx.studio/app", editor.substringBefore('?'))
        val files = uri.query
        assertTrue(files.startsWith("files=[\"") && files.endsWith("\"]"))
        return URI(files.removePrefix("files=[\"").removeSuffix("\"]")).also {
            assertEquals("127.0.0.1", it.host)
            assertTrue(it.path.endsWith(".gpx"))
        }
    }

    private fun request(uri: URI, method: String, origin: String?): ByteArray = Socket(uri.host, uri.port).use {
        it.soTimeout = 3000
        val originHeader = origin?.let { value -> "Origin: $value\r\n" }.orEmpty()
        it.getOutputStream().write(("$method ${uri.path} HTTP/1.1\r\nHost: ${uri.authority}\r\n" +
            "$originHeader\r\n").toByteArray())
        it.getInputStream().readBytes()
    }

    @Test fun onlyEditorReceivesTheWholeFile() = runBlocking {
        val ready = CompletableDeferred<URI>()
        val done = async { BrowserGpxTransfer.deliver(WebGpxTarget.STUDIO, gpx) { ready.complete(localFile(it)) } }
        val uri = ready.await()
        assertTrue(request(uri, "GET", "https://example.org").decodeToString().startsWith("HTTP/1.1 404"))
        assertTrue(request(uri.resolve("/unknown.gpx"), "GET", "https://gpx.studio").decodeToString().startsWith("HTTP/1.1 404"))
        assertTrue(request(uri, "GET", null).decodeToString().startsWith("HTTP/1.1 404"))
        val preflight = request(uri, "OPTIONS", "https://gpx.studio").decodeToString()
        assertTrue(preflight.startsWith("HTTP/1.1 204"))
        assertTrue(preflight.contains("Access-Control-Allow-Origin: https://gpx.studio\r\n"))
        val head = request(uri, "HEAD", "https://gpx.studio").decodeToString()
        assertTrue(head.contains("Content-Length: ${gpx.size}\r\n"))
        assertEquals("", head.substringAfter("\r\n\r\n"))
        val response = request(uri, "GET", "https://gpx.studio").decodeToString()
        assertTrue(response.startsWith("HTTP/1.1 200"))
        assertEquals(gpx.decodeToString(), response.substringAfter("\r\n\r\n"))
        assertTrue(done.await().delivered)
        assertThrows(ConnectException::class.java) { Socket(uri.host, uri.port).close() }
        Unit
    }

    private fun mapyFile(editor: String): URI {
        assertEquals("https://mapy.com/fnc/v1/gpx", editor.substringBefore('?'))
        assertTrue(URI(editor).rawQuery.startsWith("url=http%3A%2F%2F"))
        return URI(URI(editor).query.removePrefix("url=")).also {
            assertEquals("127.0.0.1", it.host)
        }
    }

    @Test fun mapyCanReadTheTrackWithOrWithoutOrigin() = runBlocking {
        for (origin in listOf(null, "https://mapy.com")) {
            val ready = CompletableDeferred<URI>()
            val done = async {
                BrowserGpxTransfer.deliver(WebGpxTarget.MAPY, gpx) { ready.complete(mapyFile(it)) }
            }
            val uri = ready.await()
            for (invalid in listOf("https://example.org", "null", "https://mapy.com\r\nOrigin: https://mapy.com")) {
                assertTrue(request(uri, "GET", invalid).decodeToString().startsWith("HTTP/1.1 404"))
            }
            assertTrue(request(uri.resolve("/wrong.gpx"), "GET", null).decodeToString().startsWith("HTTP/1.1 404"))
            assertTrue(request(uri, "OPTIONS", null).decodeToString().startsWith("HTTP/1.1 404"))
            assertTrue(request(uri, "OPTIONS", "https://mapy.com").decodeToString()
                .contains("Access-Control-Allow-Origin: https://mapy.com\r\n"))
            val head = request(uri, "HEAD", origin).decodeToString()
            assertTrue(head.startsWith("HTTP/1.1 200"))
            assertEquals("", head.substringAfter("\r\n\r\n"))
            val response = request(uri, "GET", origin).decodeToString()
            assertEquals(gpx.decodeToString(), response.substringAfter("\r\n\r\n"))
            val label = if (origin == null) "GET bez Origin" else "GET z Origin Mapy.com"
            assertEquals(BrowserTransferResult(true, label), done.await())
        }
    }

    @Test fun mapyReportsProbeEvenIfTheBrowserNeverFetchesTheTrack() = runBlocking {
        val result = BrowserGpxTransfer.deliver(WebGpxTarget.MAPY, gpx, 500) { url ->
            val uri = mapyFile(url)
            launch(Dispatchers.IO) { request(uri, "HEAD", null) }
            Unit
        }
        assertEquals(BrowserTransferResult(false, "HEAD bez Origin"), result)
    }

    @Test fun unopenedLinkExpires() = runBlocking {
        assertEquals(BrowserTransferResult(false, null), BrowserGpxTransfer.deliver(WebGpxTarget.STUDIO, gpx, 100) {})
    }

    @Test fun cancellingWhileBrowserIsWaitingClosesTheListener() = runBlocking {
        val ready = CompletableDeferred<URI>()
        val job = async { BrowserGpxTransfer.deliver(WebGpxTarget.STUDIO, gpx) { ready.complete(localFile(it)) } }
        val uri = ready.await()
        Socket(uri.host, uri.port).use { job.cancelAndJoin() }
        assertThrows(ConnectException::class.java) { Socket(uri.host, uri.port).close() }
        Unit
    }
}
