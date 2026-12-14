package pl.example.gpxgenerator.gpx

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import pl.example.gpxgenerator.generator.RouteCandidate
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.model.RoutePreferences
import java.io.File
import java.io.IOException
import javax.xml.parsers.DocumentBuilderFactory

class SavedRouteStoreTest {
    @get:Rule val temp = TemporaryFolder()
    private val dir get() = File(temp.root, "saved_routes")
    private val points = listOf(GeoPoint(50.0, 20.0), GeoPoint(49.8, 19.5), GeoPoint(49.7, 19.2))
    private fun candidate(track: List<GeoPoint> = points) =
        RouteCandidate(track.first(), track.last(), track, RoutePreferences(), 99.765, track.size,
            viaPoints = listOf(track[1]))

    @Test fun savesNamedGpxAndRestoresTrackAndWaypointsAfterRestart() {
        val store = SavedRouteStore(dir)
        assertTrue(store.list().isEmpty())
        val name = "Żywiec & <góry> / objazd"
        val first = store.save(candidate(), "  $name  ", 0)
        val reopened = SavedRouteStore(dir)
        val item = reopened.list().single()
        assertEquals(first.id, item.id)
        assertEquals(name, item.name)
        assertEquals(99.765, item.distanceKm, 0.0)
        assertEquals(0L, item.savedAt)
        val file = reopened.file(item.id)
        assertEquals(file.length(), item.sizeBytes)
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        assertEquals(name, doc.getElementsByTagName("name").item(0).textContent)
        assertEquals("1970-01-01T00:00:00Z", doc.getElementsByTagName("time").item(0).textContent)
        assertEquals(1, doc.getElementsByTagName("trkseg").length)
        assertEquals(0, doc.getElementsByTagName("rte").length)
        assertEquals(SavedTrack(points, listOf(points[1])), reopened.read(item.id))
    }

    @Test fun automaticSplitSettingSurvivesSavingWithoutCreatingExtraWaypoints() {
        val store = SavedRouteStore(dir)
        store.save(candidate().copy(automaticStages = true), "Etapami", staged = true)
        val saved = store.list().single()
        assertTrue(saved.staged)
        assertTrue(saved.automaticStages)
        val restored = store.restore(saved, store.read(saved.id))
        assertTrue(restored.automaticStages)
        assertEquals(listOf(points[1]), restored.viaPoints)
    }

    @Test fun repeatedNamesAreIndependentAndNewestComesFirst() {
        val store = SavedRouteStore(dir)
        val old = store.save(candidate(), "Trasa", 10)
        val recent = store.save(candidate(points.reversed()), "Trasa", 11)
        assertNotEquals(old.id, recent.id)
        assertEquals(listOf(recent.id, old.id), store.list().map { it.id })
        store.delete(old.id)
        assertFalse(store.file(old.id).exists())
        assertEquals(recent.id, store.list().single().id)
        assertEquals(points.reversed(), store.read(recent.id).points)
    }

    @Test fun overviewIsBoundedButFullLoopIsPreserved() {
        val store = SavedRouteStore(dir)
        val loop = List(5000) { GeoPoint(50.0, 20.0 + it / 100000.0) } + points.first()
        val item = store.save(candidate(loop), "Pętla")
        val coords = store.list().single().preview
        assertEquals(256, coords.size)
        assertEquals(loop.first().latitude, coords.first(), 0.0)
        assertEquals(loop.last().longitude, coords.last(), 0.0)
        assertEquals(loop, store.read(item.id).points)
    }

    @Test fun incompleteAndCorruptRecordsDoNotHideOtherRoutes() {
        val store = SavedRouteStore(dir)
        val valid = store.save(candidate(), "Widoczna")
        val broken = store.save(candidate(), "Przerwana")
        store.file(broken.id).writeText("broken")
        val damaged = store.save(candidate(), "Uszkodzona")
        File(store.file(damaged.id).parentFile, "summary.json").writeText("{}")
        File(dir, ".staging").mkdir()
        assertEquals(valid.id, store.list().single().id)
    }

    @Test fun rejectsUnsafeIdsAndInvalidNames() {
        val store = SavedRouteStore(dir)
        val file = temp.newFile("unrelated")
        assertThrows(IllegalArgumentException::class.java) { store.delete("../unrelated") }
        assertTrue(file.exists())
        for (name in listOf(" ", "a".repeat(81), "a\u0000b")) {
            assertThrows(IllegalArgumentException::class.java) { store.save(candidate(), name) }
        }
        assertTrue(store.list().isEmpty())
    }

    @Test fun failedWriteLeavesNoVisibleEntry() {
        val occupied = temp.newFile("file")
        val store = SavedRouteStore(occupied)
        assertThrows(IOException::class.java) { store.save(candidate(), "Trasa") }
        assertTrue(occupied.isFile)
    }
}
