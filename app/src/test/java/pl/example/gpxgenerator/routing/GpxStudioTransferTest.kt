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

class GpxStudioTransferTest {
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
        val done = async { GpxStudioTransfer.deliver(gpx) { ready.complete(localFile(it)) } }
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

    @Test fun unopenedLinkExpires() = runBlocking {
        assertFalse(GpxStudioTransfer.deliver(gpx, 100) {})
    }

    @Test fun cancellingWhileBrowserIsWaitingClosesTheListener() = runBlocking {
        val ready = CompletableDeferred<URI>()
        val job = async { GpxStudioTransfer.deliver(gpx) { ready.complete(localFile(it)) } }
        val uri = ready.await()
        Socket(uri.host, uri.port).use { job.cancelAndJoin() }
        assertThrows(ConnectException::class.java) { Socket(uri.host, uri.port).close() }
        Unit
    }
}
