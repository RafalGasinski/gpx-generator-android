package pl.example.gpxgenerator.routing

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

    private fun request(uri: URI, method: String, origin: String): ByteArray = Socket(uri.host, uri.port).use {
        it.soTimeout = 3000
        it.getOutputStream().write(("$method ${uri.path} HTTP/1.1\r\nHost: ${uri.authority}\r\n" +
            "Origin: $origin\r\n\r\n").toByteArray())
        it.getInputStream().readBytes()
    }

    @Test fun onlyEditorReceivesTheWholeFile() = runBlocking {
        val ready = CompletableDeferred<URI>()
        val done = async { BrowserGpxTransfer.deliver(WebGpxTarget.STUDIO, gpx) { ready.complete(localFile(it)) } }
        val uri = ready.await()
        assertTrue(request(uri, "GET", "https://example.org").decodeToString().startsWith("HTTP/1.1 404"))
        assertTrue(request(uri.resolve("/unknown.gpx"), "GET", "https://gpx.studio").decodeToString().startsWith("HTTP/1.1 404"))
        val preflight = request(uri, "OPTIONS", "https://gpx.studio").decodeToString()
        assertTrue(preflight.startsWith("HTTP/1.1 204"))
        assertTrue(preflight.contains("Access-Control-Allow-Origin: https://gpx.studio\r\n"))
        val response = request(uri, "GET", "https://gpx.studio").decodeToString()
        assertTrue(response.startsWith("HTTP/1.1 200"))
        assertEquals(gpx.decodeToString(), response.substringAfter("\r\n\r\n"))
        assertTrue(done.await())
        assertThrows(ConnectException::class.java) { Socket(uri.host, uri.port).close() }
        Unit
    }

    @Test fun mapyImportLinksDirectlyToTheTrackAndOnlyMapyCanReadIt() = runBlocking {
        val ready = CompletableDeferred<String>()
        val done = async {
            BrowserGpxTransfer.deliver(WebGpxTarget.MAPY, gpx) { ready.complete(it) }
        }
        val link = URI(ready.await())
        assertEquals("https://mapy.com/fnc/v1/gpx", link.toString().substringBefore('?'))
        assertTrue(link.rawQuery.startsWith("url=http%3A%2F%2F"))
        val file = URI(link.query.removePrefix("url="))
        assertEquals("127.0.0.1", file.host)
        assertTrue(file.path.endsWith(".gpx"))
        assertTrue(request(file, "GET", "https://gpx.studio").decodeToString().startsWith("HTTP/1.1 404"))
        val preflight = request(file, "OPTIONS", "https://mapy.com").decodeToString()
        assertTrue(preflight.startsWith("HTTP/1.1 204"))
        assertTrue(preflight.contains("Access-Control-Allow-Origin: https://mapy.com\r\n"))
        val head = request(file, "HEAD", "https://mapy.com").decodeToString()
        assertTrue(head.contains("Content-Length: ${gpx.size}\r\n"))
        assertEquals("", head.substringAfter("\r\n\r\n"))
        val response = request(file, "GET", "https://mapy.com").decodeToString()
        assertEquals(gpx.decodeToString(), response.substringAfter("\r\n\r\n"))
        assertTrue(done.await())
    }

    @Test fun unopenedLinkExpires() = runBlocking {
        assertFalse(BrowserGpxTransfer.deliver(WebGpxTarget.STUDIO, gpx, 100) {})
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
