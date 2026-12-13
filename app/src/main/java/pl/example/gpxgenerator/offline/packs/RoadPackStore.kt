package pl.example.gpxgenerator.offline.packs

import java.io.File
import java.io.InputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

class RoadPackStore(private val directory: File) {
    companion object {
        private val mutationLock = Any()
        private val activeStaging = HashSet<File>()
        private val releasePattern = Regex("[a-z0-9][a-z0-9-]{0,79}")
    }

    private val previous get() = File(directory.parentFile, ".${directory.name}.previous")

    /** A crash between the two directory renames restores the complete previous set. */
    private fun recover() {
        if (previous.exists()) {
            if (!directory.exists() && !previous.renameTo(directory)) throw IOException("Nie można przywrócić poprzednich map")
            if (directory.exists()) previous.deleteRecursively()
        }
        directory.parentFile?.listFiles()?.filter { it.name.startsWith(".${directory.name}.update-") }
            ?.filterNot { it.absoluteFile in activeStaging }?.forEach { it.deleteRecursively() }
    }

    fun release(): String? = synchronized(mutationLock) {
        recover()
        File(directory, "release.txt").takeIf { it.isFile }?.readText()?.trim()?.takeIf { releasePattern.matches(it) }
    }

    fun identifyRelease(release: String) = synchronized(mutationLock) {
        require(releasePattern.matches(release))
        recover()
        if (directory.isDirectory) {
            val temp = File(directory, ".release.part")
            temp.writeText(release)
            move(temp, File(directory, "release.txt"))
        }
    }

    fun packs(): List<RoadPackInfo> = synchronized(mutationLock) {
        recover()
        directory.listFiles().orEmpty()
        .filter { it.isFile && it.name.endsWith(".gpxroads") }.sortedBy { it.name }
        .mapNotNull { file -> runCatching { info(file, RoadPackReader.inspect(file)) }.getOrNull() }
    }

    fun import(name: String, source: InputStream, onBytes: (Long) -> Unit = {}): RoadPackInfo = synchronized(mutationLock) {
        recover()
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
            return@synchronized info(target, meta)
        } finally { temp.delete() }
    }

    fun remove(pack: RoadPackInfo) = synchronized(mutationLock) {
        recover()
        if (pack.file.canonicalFile.parentFile != directory.canonicalFile) throw IOException("Paczka poza katalogiem importu")
        if (pack.file.exists() && !pack.file.delete()) throw IOException("Nie można usunąć kopii paczki")
        if (directory.listFiles().orEmpty().none { it.name.endsWith(".gpxroads") }) File(directory, "release.txt").delete()
    }

    fun removeAll() = synchronized(mutationLock) {
        recover()
        if (!directory.exists()) return@synchronized
        val files = directory.listFiles() ?: throw IOException("Nie można odczytać katalogu map")
        // Include damaged packs which cannot appear in packs().
        for (file in files.filter { it.name.endsWith(".gpxroads") || it.name == "release.txt" }) {
            if (!file.delete()) throw IOException("Nie można usunąć map: ${file.name}")
        }
    }

    /** Verify a complete candidate before replacing active maps; inputs remain reusable on failure. */
    fun replaceAll(release: String, packs: List<Pair<RemoteRoadPack, File>>, checkpoint: () -> Unit = {}) = synchronized(mutationLock) {
        require(releasePattern.matches(release))
        require(packs.isNotEmpty() && packs.map { it.first.id }.distinct().size == packs.size)
        recover()
        val parent = requireNotNull(directory.absoluteFile.parentFile)
        if (!parent.isDirectory && !parent.mkdirs()) throw IOException("Nie można utworzyć katalogu map")
        val staged = Files.createTempDirectory(parent.toPath(), ".${directory.name}.update-").toFile()
        activeStaging.add(staged.absoluteFile)
        try {
            var sources: Set<RoadPackSource>? = null
            var version: Int? = null
            for ((pack, file) in packs) {
                checkpoint()
                require(releasePattern.matches(pack.id) && pack.formatVersion in 2..3)
                if (file.length() != pack.sizeBytes || sha256(file, checkpoint) != pack.sha256) {
                    throw IOException("Nieprawidłowa suma kontrolna aktualizacji map")
                }
                val meta = RoadPackReader.inspect(file, verifyContent = true, checkpoint = checkpoint)
                if (meta.version != pack.formatVersion || meta.bounds != pack.bounds ||
                    meta.name != pack.name || meta.coveredBounds != pack.coveredBounds) {
                    throw IOException("Paczka aktualizacji nie odpowiada katalogowi")
                }
                if (sources != null && (sources != meta.sources.toSet() || version != meta.version)) {
                    throw IOException("Aktualizacja zawiera różne wersje danych OSM")
                }
                sources = meta.sources.toSet()
                version = meta.version
                val target = File(staged, pack.fileName)
                try {
                    Files.createLink(target.toPath(), file.toPath())
                } catch (_: IOException) {
                    file.inputStream().use { input -> target.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            checkpoint()
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                    } }
                }
            }
            File(staged, "release.txt").writeText(release)
            checkpoint()
            // No cancellation point inside publication. Startup recovers an interrupted rename pair.
            if (directory.exists() && !directory.renameTo(previous)) throw IOException("Nie można przygotować wymiany map")
            if (!staged.renameTo(directory)) {
                if (previous.exists()) previous.renameTo(directory)
                throw IOException("Nie można zainstalować aktualizacji map")
            }
            previous.deleteRecursively()
        } finally {
            staged.deleteRecursively()
            activeStaging.remove(staged.absoluteFile)
        }
    }

    private fun move(from: File, to: File) {
        try {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun info(file: File, meta: RoadPackManifest) = RoadPackInfo(file, meta.name, file.length(), meta.bounds, meta.createdAt, meta.coveredBounds)
}
