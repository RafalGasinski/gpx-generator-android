package pl.example.gpxgenerator.offline.packs

import java.io.File
import java.io.InputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

class RoadPackStore(private val directory: File) {
    fun packs(): List<RoadPackInfo> = directory.listFiles().orEmpty()
        .filter { it.isFile && it.name.endsWith(".gpxroads") }.sortedBy { it.name }
        .mapNotNull { file -> runCatching { info(file, RoadPackReader.inspect(file)) }.getOrNull() }

    fun import(name: String, source: InputStream, onBytes: (Long) -> Unit = {}): RoadPackInfo {
        if (!name.endsWith(".gpxroads", ignoreCase = true)) throw IOException("Wybierz paczkę dróg .gpxroads.")
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Nie można utworzyć katalogu paczek OSM")
        val base = name.dropLast(9).map { if (it.isLetterOrDigit() || it in "-_. ") it else '_' }
            .joinToString("").trim('.', ' ').take(120).ifEmpty { "drogi" }
        val target = File(directory, "$base.gpxroads")
        val temp = File.createTempFile(".import-", ".part", directory)
        var copied = 0L
        try {
            temp.outputStream().buffered(64 * 1024).use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = source.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    copied += count
                    if (copied > 2L * 1024 * 1024 * 1024) throw IOException("Paczka OSM przekracza 2 GiB")
                    onBytes(copied)
                }
            }
            val meta = RoadPackReader.inspect(temp, verifyContent = true, checkpoint = { onBytes(copied) })
            try {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            return info(target, meta)
        } finally { temp.delete() }
    }

    fun remove(pack: RoadPackInfo) {
        if (pack.file.canonicalFile.parentFile != directory.canonicalFile) throw IOException("Paczka poza katalogiem importu")
        if (pack.file.exists() && !pack.file.delete()) throw IOException("Nie można usunąć kopii paczki")
    }

    private fun info(file: File, meta: RoadPackManifest) = RoadPackInfo(file, meta.name, file.length(), meta.bounds, meta.createdAt, meta.coveredBounds)
}
