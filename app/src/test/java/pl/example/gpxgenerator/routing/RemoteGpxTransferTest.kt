package pl.example.gpxgenerator.routing

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class RemoteGpxTransferTest {
    private val now = 1_800_000_000_000L
    private val id = "11111111-1111-4111-8111-111111111111"
    private val connection = GpxTransferConnection("https://transfer.example", "a".repeat(32) + ".signature")
    private fun response(code: Int = 201, body: String, inspect: (okhttp3.Request) -> Unit = {}): RemoteGpxTransfer {
        return RemoteGpxTransfer(OkHttpClient.Builder().addInterceptor { chain ->
            inspect(chain.request())
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(code).message("test").body(body.toResponseBody()).build()
        }.build())
    }

    @Test fun uploadUsesScopedTokenAndPassesWholeHttpsUrlToMapy() = runBlocking {
        val url = "https://transfer.example/files/$id.gpx"
        val client = response(body = """{"url":"$url","expiresAt":${now + 600_000}}""") {
            assertEquals("POST", it.method)
            assertEquals("/v1/transfers", it.url.encodedPath)
            assertEquals("Bearer ${connection.uploadToken}", it.header("Authorization"))
            assertEquals("application/gpx+xml", it.body?.contentType().toString())
        }
        val transfer = client.upload(connection, "<gpx/>".toByteArray(), now)
        assertEquals(UploadedGpx(url, now + 600_000), transfer)
        val imported = URI(WebGpxTarget.MAPY.importUrl(transfer.url))
        assertEquals("https://mapy.com/fnc/v1/gpx", imported.toString().substringBefore('?'))
        assertEquals("url=$url", imported.query)
    }

    @Test fun unsafeOrExpiredReadUrlsAreNeverOpened() = runBlocking {
        for (url in listOf("http://transfer.example/files/$id.gpx", "https://evil.example/files/$id.gpx",
            "https://user:password@transfer.example/files/$id.gpx", "https://transfer.example/admin",
            "https://transfer.example/files/$id.gpx?secret=bad", "https://transfer.example:444/files/$id.gpx")) {
            try {
                response(body = """{"url":"$url","expiresAt":${now + 600_000}}""")
                    .upload(connection, byteArrayOf(1), now)
                fail("Unsafe URL accepted")
            } catch (_: IOException) { }
        }
        for (expiry in listOf(now, now + 3_600_000)) {
            try {
                response(body = """{"url":"https://transfer.example/files/$id.gpx","expiresAt":$expiry}""")
                    .upload(connection, byteArrayOf(1), now)
                fail("Invalid expiry accepted")
            } catch (_: IOException) { }
        }
    }

    @Test fun failedUploadsDoNotExposeServerResponseOrToken() = runBlocking {
        for (code in listOf(401, 413, 429, 500, 302)) {
            try {
                response(code, "SECRET SERVER RESPONSE").upload(connection, byteArrayOf(1), now)
                fail("HTTP failure accepted")
            } catch (e: IOException) {
                assertFalse(e.message.orEmpty().contains("SECRET"))
                assertFalse(e.message.orEmpty().contains(connection.uploadToken))
            }
        }
    }

    @Test fun hugeResponsesAndHugeUploadsAreRejected() = runBlocking {
        try {
            response(body = "x".repeat(20_000)).upload(connection, byteArrayOf(1), now)
            fail("Huge response accepted")
        } catch (_: IOException) { }
        try {
            response(body = "").upload(connection, ByteArray(RemoteGpxTransfer.MAX_BYTES + 1), now)
            fail("Huge upload accepted")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun removalTargetsOnlyTheSameServiceWithTheTesterToken() = runBlocking {
        var removed = false
        val client = response(204, "") {
            assertEquals("DELETE", it.method)
            assertEquals("/files/$id.gpx", it.url.encodedPath)
            assertEquals("Bearer ${connection.uploadToken}", it.header("Authorization"))
            removed = true
        }
        client.remove(connection, UploadedGpx("https://transfer.example/files/$id.gpx", now))
        assertTrue(removed)
        try {
            client.remove(connection, UploadedGpx("https://evil.example/files/$id.gpx", now))
            fail("Token sent to another host")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun invalidServiceConfigurationCannotSendTheToken() = runBlocking {
        val client = response(body = "") { fail("Request should not be sent") }
        for (endpoint in listOf("http://transfer.example", "https://user:pass@transfer.example",
            "https://transfer.example?token=bad", "https://transfer.example/wrong")) {
            try {
                client.upload(connection.copy(endpoint = endpoint), byteArrayOf(1), now)
                fail("Invalid configuration accepted")
            } catch (_: IllegalArgumentException) { }
        }
    }

    @Test fun cancellationStopsWaitingForTheUpload() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val client = response(body = "") {
            started.complete(Unit)
            release.await(3, TimeUnit.SECONDS)
        }
        val task = async { client.upload(connection, byteArrayOf(1), now) }
        try {
            started.await()
            task.cancelAndJoin()
            assertTrue(task.isCancelled)
        } finally { release.countDown() }
    }
}
