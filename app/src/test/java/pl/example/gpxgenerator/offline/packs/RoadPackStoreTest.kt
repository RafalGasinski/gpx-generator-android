package pl.example.gpxgenerator.offline.packs

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class RoadPackStoreTest {
    @get:Rule val temp = TemporaryFolder()
    private fun bytes() = javaClass.getResourceAsStream("/roadpacks/two-tiles.gpxroads")!!.use { it.readBytes() }

    @Test fun `import persists a validated private copy and only deletes that copy`() {
        val directory = temp.newFolder()
        val store = RoadPackStore(directory)
        val original = temp.newFile("original.gpxroads").also { it.writeBytes(bytes()) }
        val pack = original.inputStream().use { store.import("test.gpxroads", it) }
        assertEquals("test.gpxroads", pack.file.name)
        assertEquals("Synthetic two-tile pack", pack.name)
        assertEquals(listOf(pack), RoadPackStore(directory).packs())
        store.remove(pack)
        assertTrue(store.packs().isEmpty())
        assertTrue(original.exists())
    }

    @Test fun `invalid replacement preserves existing complete pack and removes temporary files`() {
        val directory = temp.newFolder()
        val store = RoadPackStore(directory)
        val pack = store.import("test.gpxroads", bytes().inputStream())
        assertThrows(IOException::class.java) { store.import("test.gpxroads", byteArrayOf(0).inputStream()) }
        assertArrayEquals(bytes(), pack.file.readBytes())
        assertEquals(1, directory.listFiles()!!.size)
    }

    @Test fun `cancelled import cleans up without adding a pack`() {
        val directory = temp.newFolder()
        val store = RoadPackStore(directory)
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            store.import("test.gpxroads", bytes().inputStream()) { throw java.util.concurrent.CancellationException() }
        }
        assertTrue(directory.listFiles()!!.isEmpty())
    }

    @Test fun `document name is sanitized and external files cannot be removed`() {
        val directory = temp.newFolder()
        val store = RoadPackStore(directory)
        val pack = store.import("../../escape.gpxroads", bytes().inputStream())
        assertEquals(directory.canonicalFile, pack.file.canonicalFile.parentFile)
        val outside = temp.newFile().also { it.writeText("keep") }
        assertThrows(IOException::class.java) { store.remove(pack.copy(file = outside)) }
        assertTrue(outside.exists())
        for (extension in listOf("obf", "osf")) {
            assertThrows(IOException::class.java) { store.import("test.$extension", bytes().inputStream()) }
        }
    }

    @Test fun `remove all clears installed and damaged maps plus release but preserves external files`() {
        val directory = temp.newFolder()
        val store = RoadPackStore(directory)
        val original = temp.newFile("original.gpxroads").also { it.writeBytes(bytes()) }
        original.inputStream().use { store.import("first.gpxroads", it) }
        store.import("second.gpxroads", bytes().inputStream())
        val damaged = java.io.File(directory, "damaged.gpxroads").also { it.writeText("broken") }
        store.identifyRelease("pl-2026-11-30-r01")

        store.removeAll()

        assertTrue(RoadPackStore(directory).packs().isEmpty())
        assertNull(store.release())
        assertFalse(damaged.exists())
        assertTrue(directory.listFiles()!!.isEmpty())
        assertArrayEquals(bytes(), original.readBytes())
        store.removeAll()
    }
}
