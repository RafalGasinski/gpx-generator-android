package pl.example.gpxgenerator.offline.packs

import com.google.gson.Gson
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import pl.example.gpxgenerator.network.RoadBounds
import java.io.File
import java.io.IOException
import java.util.concurrent.CancellationException

/** Interceptors return local bytes before any network transport or DNS lookup. */
class RoadPackDownloadClientTest {
    @get:Rule val temp = TemporaryFolder()
    private fun bytes() = javaClass.getResourceAsStream("/roadpacks/two-tiles-v2.gpxroads")!!.use { it.readBytes() }
    private fun pack(): RemoteRoadPack {
        val file = temp.newFile().also { it.writeBytes(bytes()) }
        return RemoteRoadPack("test","Synthetic two-tile pack","releases/test-001/test.gpxroads",file.length(),
            sha256(file),RoadBounds(50.0,20.0,50.24,20.49),2)
    }
    private fun client(directory: File, respond: (Request) -> Response): RoadPackDownloadClient =
        RoadPackDownloadClient(directory,"https://example.invalid",OkHttpClient.Builder().addInterceptor { respond(it.request()) }.build())
    private fun response(request: Request, body: ByteArray, code: Int = 200, range: String? = null): Response =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("test")
            .body(body.toResponseBody()).apply { if (range != null) header("Content-Range",range) }.build()

    @Test fun `downloads verifies installs and detects installed content offline`() {
        val pack = pack()
        val directory = temp.newFolder()
        val storeDir = temp.newFolder()
        val client = client(directory) { response(it,bytes()) }
        val file = client.download(pack)
        assertArrayEquals(bytes(),file.readBytes())
        val info = client.install(pack,file,RoadPackStore(storeDir))
        assertEquals(pack.fileName,info.file.name)
        assertFalse(file.exists())
        assertTrue(client.installed(pack,storeDir))
        info.file.writeBytes(byteArrayOf(1))
        assertFalse(client.installed(pack,storeDir))
    }

    @Test fun `resumes a validated range into existing partial file`() {
        val pack = pack()
        val directory = temp.newFolder()
        File(directory,"${pack.id}-${pack.sha256}.part").writeBytes(bytes().take(17).toByteArray())
        val client = client(directory) { request ->
            assertEquals("bytes=17-",request.header("Range"))
            response(request,bytes().drop(17).toByteArray(),206,"bytes 17-${pack.sizeBytes-1}/${pack.sizeBytes}")
        }
        assertArrayEquals(bytes(),client.download(pack).readBytes())
    }

    @Test fun `server ignoring range restarts without duplicating prefix`() {
        val pack = pack()
        val directory = temp.newFolder()
        File(directory,"${pack.id}-${pack.sha256}.part").writeBytes(bytes().take(17).toByteArray())
        val client = client(directory) { response(it,bytes()) }
        assertArrayEquals(bytes(),client.download(pack).readBytes())
    }

    @Test fun `bad range and HTTP errors leave partial data untouched`() {
        for (code in listOf(206,502)) {
            val pack = pack()
            val directory = temp.newFolder()
            val partial = File(directory,"${pack.id}-${pack.sha256}.part").also { it.writeBytes(bytes().take(17).toByteArray()) }
            val client = client(directory) { response(it,bytes(),code,"bytes 0-5/6") }
            assertThrows(IOException::class.java) { client.download(pack) }
            assertArrayEquals(bytes().take(17).toByteArray(),partial.readBytes())
        }
    }

    @Test fun `wrong checksum cannot replace installed good pack`() {
        val pack = pack().copy(sha256="0".repeat(64))
        val directory = temp.newFolder()
        val storeDir = temp.newFolder()
        val store = RoadPackStore(storeDir)
        val old = store.import(pack.fileName,bytes().inputStream())
        val client = client(directory) { response(it,bytes()) }
        assertThrows(IOException::class.java) { client.download(pack) }
        assertArrayEquals(bytes(),old.file.readBytes())
        assertTrue(directory.listFiles()!!.isEmpty())
    }

    @Test fun `cancellation retains download and complete retry needs no new HTTP`() {
        val pack = pack()
        val directory = temp.newFolder()
        val client = client(directory) { response(it,bytes()) }
        assertThrows(CancellationException::class.java) {
            client.download(pack,onBytes = { if (it > 0) throw CancellationException() })
        }
        assertTrue(directory.listFiles()!!.single().length() > 0)
        val retry = client(directory) { error("Complete retained data must not be fetched again") }
        assertArrayEquals(bytes(),retry.download(pack).readBytes())
    }

    @Test fun `pack mismatching catalog metadata is rejected after checksum`() {
        val pack = pack().copy(name="Wrong region")
        val client = client(temp.newFolder()) { response(it,bytes()) }
        assertThrows(IOException::class.java) { client.download(pack) }
    }

    @Test fun `incompatible overlapping snapshots are not installed`() {
        val pack = pack()
        val storeDir = temp.newFolder()
        val store = RoadPackStore(storeDir)
        val oldBytes = bytes()
        // An unrelated source snapshot must be blocked, even within the same format.
        val old = store.import("old.gpxroads",oldBytes.inputStream())
        val changed = rewriteSources(old.file)
        old.file.writeBytes(changed)
        val client = client(temp.newFolder()) { response(it,bytes()) }
        val file = client.download(pack)
        assertThrows(IOException::class.java) { client.install(pack,file,store) }
        assertEquals(listOf("old.gpxroads"),store.packs().map { it.file.name })
    }

    @Test fun `overlapping v1 and v2 cannot be mixed even when source snapshots match`() {
        val pack = pack()
        val store = RoadPackStore(temp.newFolder())
        val oldBytes = javaClass.getResourceAsStream("/roadpacks/two-tiles.gpxroads")!!.use { it.readBytes() }
        store.import("old.gpxroads",oldBytes.inputStream())
        val client = client(temp.newFolder()) { response(it,bytes()) }
        val file = client.download(pack)
        assertThrows(IOException::class.java) { client.install(pack,file,store) }
        assertEquals(1,store.packs().size)
    }

    private fun rewriteSources(file: File): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(out).use { output -> java.util.zip.ZipFile(file).use { zip ->
            zip.entries().asSequence().forEach { entry ->
                output.putNextEntry(java.util.zip.ZipEntry(entry.name))
                val bytes = zip.getInputStream(entry).use { it.readBytes() }
                if (entry.name == "manifest.json") {
                    output.write(bytes.toString(Charsets.UTF_8).replace("2026-01-01T00:00:00Z","2026-02-01T00:00:00Z").toByteArray())
                } else output.write(bytes)
                output.closeEntry()
            }
        } }
        return out.toByteArray()
    }

    @Test fun `catalog is bounded and downloaded without network`() {
        val pack = pack()
        val catalog = RoadPackCatalog(1,"test-001",listOf(pack),listOf(RoadRegion("test","Test",listOf("test"))))
        val client = client(temp.newFolder()) {
            assertEquals("no-cache", it.header("Cache-Control"))
            response(it,Gson().toJson(catalog).toByteArray())
        }
        assertEquals(catalog,client.catalog())
        val oversized = client(temp.newFolder()) { response(it,ByteArray(RoadPackCatalogCodec.MAX_BYTES+1)) }
        assertThrows(IOException::class.java) { oversized.catalog() }
    }
    @Test fun newCatalogReplacesAnOldFormatAndChangedPackIdWithoutManualDeletion() {
        val original = pack()
        val source = temp.newFile().also { it.writeBytes(bytes()) }
        val updated = temp.newFile()
        java.util.zip.ZipFile(source).use { zip ->
            java.util.zip.ZipOutputStream(updated.outputStream()).use { out ->
                for (entry in zip.entries().asSequence()) {
                    var data = zip.getInputStream(entry).use { it.readBytes() }
                    if (entry.name == "manifest.json") {
                        val meta = Gson().fromJson(data.decodeToString(), RoadPackManifest::class.java)
                        data = Gson().toJson(meta.copy(version = 3, coverage = listOf(meta.bounds))).toByteArray()
                    }
                    out.putNextEntry(java.util.zip.ZipEntry(entry.name))
                    out.write(data)
                    out.closeEntry()
                }
            }
        }
        val next = original.copy(id = "fine", path = "releases/pl-2026-11-30-r01/fine.gpxroads",
            sizeBytes = updated.length(), sha256 = sha256(updated), formatVersion = 3, coverage = listOf(original.bounds))
        val catalog = RoadPackCatalog(1, "pl-2026-11-30-r01", listOf(next), listOf(RoadRegion("test", "Test", listOf(next.id))))
        val storeDirectory = temp.newFolder()
        val store = RoadPackStore(storeDirectory)
        store.import(original.fileName, bytes().inputStream())
        store.identifyRelease("pl-2026-12-01")
        val client = client(temp.newFolder()) { request ->
            when (request.url.encodedPath) {
                "/catalog/regions.json" -> response(request, Gson().toJson(catalog).toByteArray())
                "/" + next.path -> response(request, updated.readBytes())
                else -> error("Unexpected URL")
            }
        }
        val available = client.catalog()
        assertTrue(available.hasUpdates(store.packs(), emptySet(), store.release()))
        val targets = available.updatePacks(store.packs(), emptyList())
        assertEquals(listOf(next), targets)
        val incoming = targets.map { it to client.download(it) }
        assertEquals(listOf(original.fileName), store.packs().map { it.file.name })
        store.replaceAll(available.release, incoming)
        assertEquals(available.release, store.release())
        assertEquals(listOf(next.fileName), store.packs().map { it.file.name })
        assertTrue(client.installed(next, storeDirectory))
        assertFalse(available.hasUpdates(store.packs(), setOf(next.id), store.release()))
    }

}
