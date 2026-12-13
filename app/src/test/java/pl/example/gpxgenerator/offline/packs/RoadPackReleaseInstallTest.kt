package pl.example.gpxgenerator.offline.packs

import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.concurrent.CancellationException
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class RoadPackReleaseInstallTest {
    @get:Rule val temp = TemporaryFolder()
    private val release = "pl-2026-11-30-r01"
    private fun fixture(version: Int = 2): File = temp.newFile().also { file ->
        val name = if (version == 1) "two-tiles.gpxroads" else "two-tiles-v2.gpxroads"
        javaClass.getResourceAsStream("/roadpacks/$name")!!.use { input -> file.writeBytes(input.readBytes()) }
    }
    private fun remote(file: File, id: String): RemoteRoadPack {
        val meta = RoadPackReader.inspect(file)
        return RemoteRoadPack(id, meta.name, "releases/$release/$id.gpxroads", file.length(), sha256(file),
            meta.bounds, meta.version, meta.coverage)
    }
    private fun legacy(store: RoadPackStore): RoadPackInfo =
        fixture(1).inputStream().use { store.import("old.gpxroads", it) }

    @Test fun replacesLegacyPacksTogetherAndRetainsReusableDownloadFiles() {
        val directory = temp.newFolder("active")
        val store = RoadPackStore(directory)
        val old = legacy(store)
        store.identifyRelease("old")
        val incoming = fixture()
        val pack = remote(incoming, "new")
        var observedOld = false
        store.replaceAll(release, listOf(pack to incoming)) {
            assertEquals(listOf(old), store.packs())
            observedOld = true
        }
        assertTrue(observedOld)
        assertEquals(listOf(pack.fileName), store.packs().map { it.file.name })
        assertEquals(release, RoadPackStore(directory).release())
        assertArrayEquals(incoming.readBytes(), store.packs().single().file.readBytes())
        assertTrue(incoming.exists())
        assertFalse(File(temp.root, ".active.previous").exists())
        store.remove(store.packs().single())
        assertNull(store.release())
    }

    @Test fun corruptLaterPackCannotReplaceAnExistingRelease() {
        val directory = temp.newFolder("active")
        val store = RoadPackStore(directory)
        val old = legacy(store)
        store.identifyRelease("old")
        val first = fixture()
        val second = fixture()
        val expected = remote(second, "second")
        second.writeBytes(byteArrayOf(0))
        assertThrows(IOException::class.java) {
            store.replaceAll(release, listOf(remote(first, "first") to first, expected to second))
        }
        assertEquals(listOf(old), store.packs())
        assertEquals("old", store.release())
        assertTrue(first.exists())
        assertFalse(temp.root.listFiles()!!.any { it.name.startsWith(".active.update-") })
    }

    @Test fun cancellationAfterPreparingAPackPreservesAllActiveMaps() {
        val directory = temp.newFolder("active")
        val store = RoadPackStore(directory)
        val old = legacy(store)
        val first = fixture()
        val second = fixture()
        assertThrows(CancellationException::class.java) {
            store.replaceAll(release, listOf(remote(first, "first") to first, remote(second, "second") to second)) {
                val prepared = temp.root.listFiles().orEmpty().filter { it.name.startsWith(".active.update-") }
                    .any { folder -> folder.listFiles().orEmpty().any { it.name.endsWith(".gpxroads") } }
                if (prepared) throw CancellationException()
            }
        }
        assertEquals(listOf(old), store.packs())
        assertTrue(first.exists() && second.exists())
        assertFalse(temp.root.listFiles()!!.any { it.name.startsWith(".active.update-") })
    }

    @Test fun sourceMismatchCannotPublishAMixedSnapshot() {
        val store = RoadPackStore(temp.newFolder("active"))
        val old = legacy(store)
        val first = fixture()
        val changed = temp.newFile()
        ZipFile(first).use { zip ->
            ZipOutputStream(changed.outputStream()).use { out ->
                for (entry in zip.entries().asSequence()) {
                    var bytes = zip.getInputStream(entry).use { it.readBytes() }
                    if (entry.name == "manifest.json") {
                        val meta = Gson().fromJson(bytes.decodeToString(), RoadPackManifest::class.java)
                        bytes = Gson().toJson(meta.copy(sources = meta.sources.map {
                            it.copy(osmTimestamp = "2026-12-01T21:26:17Z")
                        })).toByteArray()
                    }
                    out.putNextEntry(ZipEntry(entry.name))
                    out.write(bytes)
                    out.closeEntry()
                }
            }
        }
        assertThrows(IOException::class.java) {
            store.replaceAll(release, listOf(remote(first, "first") to first, remote(changed, "second") to changed))
        }
        assertEquals(listOf(old), store.packs())
    }

    @Test fun restartDuringPublicationRestoresThePreviousCompleteDirectory() {
        val directory = temp.newFolder("active")
        val store = RoadPackStore(directory)
        val old = legacy(store)
        store.identifyRelease("old")
        val previous = File(temp.root, ".active.previous")
        assertTrue(directory.renameTo(previous))
        val abandoned = File(temp.root, ".active.update-interrupted").apply { mkdirs() }
        File(abandoned, "unfinished").writeText("incomplete")
        val reopened = RoadPackStore(directory)
        assertEquals(listOf(old), reopened.packs())
        assertEquals("old", reopened.release())
        assertFalse(previous.exists())
        assertFalse(abandoned.exists())
    }

    @Test fun restartAfterPublicationKeepsNewMapsAndCleansTheOldBackup() {
        val directory = temp.newFolder("active")
        val store = RoadPackStore(directory)
        val incoming = fixture()
        val pack = remote(incoming, "new")
        store.replaceAll(release, listOf(pack to incoming))
        val previous = File(temp.root, ".active.previous").apply { mkdirs() }
        File(previous, "old.gpxroads").writeBytes(fixture(1).readBytes())
        assertEquals(listOf(pack.fileName), RoadPackStore(directory).packs().map { it.file.name })
        assertEquals(release, store.release())
        assertFalse(previous.exists())
    }

    @Test fun unchangedFilesCanBeReusedFromTheActiveDirectory() {
        val store = RoadPackStore(temp.newFolder("active"))
        val incoming = fixture()
        val pack = remote(incoming, "same")
        store.replaceAll(release, listOf(pack to incoming))
        val active = store.packs().single().file
        store.replaceAll("pl-2026-11-30-r02", listOf(pack to active))
        assertEquals("pl-2026-11-30-r02", store.release())
        assertArrayEquals(incoming.readBytes(), store.packs().single().file.readBytes())
    }
}
