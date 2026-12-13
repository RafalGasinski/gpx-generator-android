package pl.example.gpxgenerator.offline.packs

import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Public HTTPS files only. Downloads and digest computation are streamed, never loaded into RAM.
 * Call on IO. Cancellation/IO errors retain partial data for the next retry.
 */
class RoadPackDownloadClient(
    private val directory: File,
    private val baseUrl: String = BASE_URL,
    private val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(15,TimeUnit.SECONDS)
        .readTimeout(30,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
) {
    companion object {
        const val BASE_URL = "https://pub-34b7de26cef34ecd9f42c7ec51c2f8a3.r2.dev"
    }
    init { require(baseUrl.startsWith("https://")) }
    @Volatile private var activeCall: Call? = null
    fun cancel() { activeCall?.cancel() }

    fun catalog(checkpoint: () -> Unit = {}): RoadPackCatalog {
        checkpoint()
        val call = http.newCall(Request.Builder().url("${baseUrl.trimEnd('/')}/catalog/regions.json").header("Cache-Control", "no-cache").build())
        activeCall = call
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) throw IOException("Katalog regionów: HTTP ${response.code}. Spróbuj ponownie później.")
                val body = response.body ?: throw IOException("Pusty katalog regionów")
                return body.byteStream().use { stream ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        checkpoint()
                        val count = stream.read(buffer)
                        if (count < 0) break
                        if (output.size() + count > RoadPackCatalogCodec.MAX_BYTES) throw IOException("Katalog regionów jest zbyt duży")
                        output.write(buffer,0,count)
                    }
                    RoadPackCatalogCodec.parse(output.toString("UTF-8"))
                }
            }
        } finally { activeCall = null }
    }

    fun download(pack: RemoteRoadPack, checkpoint: () -> Unit = {}, onBytes: (Long) -> Unit = {}): File {
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Nie można utworzyć katalogu pobierania")
        require(Regex("[a-z0-9][a-z0-9-]{0,79}").matches(pack.id))
        require(Regex("[0-9a-f]{64}").matches(pack.sha256))
        require(pack.sizeBytes in 1..RoadPackCatalogCodec.MAX_PACK_BYTES)
        require(Regex("releases/[a-z0-9][a-z0-9-]{0,79}/${pack.id}\\.gpxroads").matches(pack.path))
        val partial = File(directory,"${pack.id}-${pack.sha256}.part")
        var offset = partial.length()
        if (offset > pack.sizeBytes) { partial.delete(); offset = 0 }
        checkpoint()
        if (offset != pack.sizeBytes) {
            val builder = Request.Builder().url("${baseUrl.trimEnd('/')}/${pack.path}")
            if (offset > 0) builder.header("Range","bytes=$offset-")
            val call = http.newCall(builder.build())
            activeCall = call
            try {
                call.execute().use { response ->
                    val append = response.code == 206
                    if (append) {
                        val range = Regex("bytes (\\d+)-(\\d+)/(\\d+)").matchEntire(response.header("Content-Range").orEmpty())
                            ?: throw IOException("Nieprawidłowa odpowiedź wznowienia pobierania")
                        val (start,end,total) = range.destructured
                        if (start.toLong() != offset || total.toLong() != pack.sizeBytes || end.toLong() != pack.sizeBytes - 1) {
                            throw IOException("Serwer zwrócił inny zakres paczki")
                        }
                    } else if (response.code == 200) offset = 0
                    else throw IOException("Pobieranie paczki: HTTP ${response.code}")
                    val body = response.body ?: throw IOException("Pusta odpowiedź paczki")
                    val length = body.contentLength()
                    if (length >= 0 && length != pack.sizeBytes - offset) throw IOException("Nieprawidłowy rozmiar paczki na serwerze")
                    var received = offset
                    onBytes(received)
                    body.byteStream().use { input -> java.io.FileOutputStream(partial,append).buffered(64*1024).use { output ->
                        val buffer = ByteArray(64*1024)
                        while (true) {
                            checkpoint()
                            val count = input.read(buffer)
                            if (count < 0) break
                            received += count
                            if (received > pack.sizeBytes) { partial.delete(); throw IOException("Paczka przekracza rozmiar z katalogu") }
                            output.write(buffer,0,count)
                            onBytes(received)
                        }
                    } }
                    if (received != pack.sizeBytes) throw IOException("Niepełne pobranie. Spróbuj ponownie, aby wznowić.")
                }
            } finally { activeCall = null }
        }
        if (sha256(partial,checkpoint) != pack.sha256) {
            partial.delete()
            throw IOException("Nieprawidłowa suma kontrolna paczki. Pobierz ją ponownie.")
        }
        val manifest = RoadPackReader.inspect(partial)
        if (!matchesCatalog(manifest, pack)) {
            partial.delete()
            throw IOException("Paczka nie odpowiada opisowi regionu")
        }
        return partial
    }

    private fun matchesCatalog(manifest: RoadPackManifest, pack: RemoteRoadPack) =
        manifest.version == pack.formatVersion && manifest.bounds == pack.bounds &&
            manifest.name == pack.name && manifest.coveredBounds == pack.coveredBounds

    fun installed(pack: RemoteRoadPack, storeDirectory: File, checkpoint: () -> Unit = {}): Boolean {
        val file = File(storeDirectory,pack.fileName)
        return try {
            file.isFile && file.length() == pack.sizeBytes && sha256(file,checkpoint) == pack.sha256
        } catch (_: IOException) {
            false // Deleted/unreadable local files must not crash the catalog screen.
        }
    }

    fun install(pack: RemoteRoadPack, file: File, store: RoadPackStore, checkpoint: () -> Unit = {}): RoadPackInfo {
        val incoming = RoadPackReader.inspect(file)
        if (!matchesCatalog(incoming, pack)) throw IOException("Paczka nie odpowiada opisowi regionu")
        // Do not install an incompatible snapshot next to overlapping old data.
        for (old in store.packs()) {
            checkpoint()
            if (old.file.name == pack.fileName) continue
            val a = old.bounds; val b = pack.bounds
            if (a.maxLat >= b.minLat && b.maxLat >= a.minLat && a.maxLon >= b.minLon && b.maxLon >= a.minLon) {
                val previous = RoadPackReader.inspect(old.file)
                if (previous.sources != incoming.sources || previous.version != incoming.version) {
                    throw IOException("Region nakłada się na starsze dane: ${old.name}. Usuń starsze paczki tego obszaru przed pobraniem nowego wydania.")
                }
            }
        }
        return file.inputStream().use { input -> store.import(pack.fileName,input) { checkpoint() } }.also { file.delete() }
    }
}

internal fun sha256(file: File, checkpoint: () -> Unit = {}): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().buffered(64*1024).use { input ->
        val bytes = ByteArray(64*1024)
        while (true) {
            checkpoint()
            val size = input.read(bytes)
            if (size < 0) break
            digest.update(bytes,0,size)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
