package pl.example.gpxgenerator.gpx

import com.google.gson.JsonParser
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import pl.example.gpxgenerator.GeneratorTab
import pl.example.gpxgenerator.GeneratorViewModel
import pl.example.gpxgenerator.generator.RouteCandidate
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.model.RoutePreferences
import pl.example.gpxgenerator.roadbook.*
import java.io.File
import java.io.IOException

class SavedRouteRestoreTest {
    @get:Rule val temp = TemporaryFolder()
    private val store get() = SavedRouteStore(temp.root)
    private val points = listOf(GeoPoint(50.0, 20.0), GeoPoint(50.1, 20.1), GeoPoint(50.2, 20.1))
    private val book = Roadbook(listOf(
        RoadbookInstruction(1, 0, points[0], 0.0, 0.0, RoadbookManeuver.START, null, emptyList()),
        RoadbookInstruction(2, 1, points[1], 12.75, 12.75, RoadbookManeuver.ROUNDABOUT, -42.125,
            listOf(JunctionArm(180.0, true, false), JunctionArm(90.0, false, true)),
            listOf(1), RoundaboutPassage(2, false, false), SurfaceNotice.ROUNDABOUT_EXIT_UNPAVED),
        RoadbookInstruction(3, 2, points[2], 23.0, 10.25, RoadbookManeuver.FINISH, null, emptyList())
    ), 23.0, listOf("Sprawdź przebieg.", "Żwir i szuter"))
    private val candidate = RouteCandidate(points.first(), points.last(), points,
        RoutePreferences(allowGravel = true, allowSchengenCrossings = true), book.totalDistanceKm,
        points.size, viaPoints = listOf(points[1]), roadbook = book)

    @Test fun savesAndRestoresExactRoadbookAndNamedTrackWithoutGraph() {
        val saved = store.save(candidate, "Północ & Południe", 123456L)
        val route = store.list().single()
        assertTrue(route.hasRoadbook)
        val track = store.read(saved.id)
        val result = store.restore(route, track)
        assertSame(track.points, result.roadPoints)
        assertEquals(candidate.roadPoints, result.roadPoints)
        assertEquals(candidate.viaPoints, result.viaPoints)
        assertEquals(candidate.preferences, result.preferences)
        assertEquals(candidate.roadbook, result.roadbook)
        assertEquals(saved.name, result.savedGpx?.name)
        assertEquals(store.file(saved.id).readText(), GpxExporter.exportToGpxString(result))
        assertFalse(store.file(saved.id).readText().contains("ROUNDABOUT"))
    }

    @Test fun olderSummaryOpensWithoutBookOrNewFields() {
        val saved = store.save(candidate.copy(roadbook = null), "Starszy zapis")
        val summary = File(store.file(saved.id).parentFile, "summary.json")
        val old = JsonParser.parseString(summary.readText()).asJsonObject
        listOf("hasRoadbook", "preferences", "staged", "loopTargetKm", "loopBearing").forEach { old.remove(it) }
        summary.writeText(old.toString())
        val route = store.list().single()
        val restored = store.restore(route, store.read(route.id))
        assertFalse(route.hasRoadbook)
        assertNull(restored.roadbook)
        assertEquals(points, restored.roadPoints)
    }

    @Test fun suppressedRoadbookDoesNotProducePartialInstructions() {
        val saved = store.save(candidate.copy(roadbookSuppressed = true), "Etapy")
        assertFalse(saved.hasRoadbook)
        assertNull(store.restore(saved, store.read(saved.id)).roadbook)
    }

    @Test fun missingOrBrokenBookCannotReplaceTheCurrentResult() {
        val saved = store.save(candidate, "Awaria")
        val model = GeneratorViewModel()
        model.currentCandidate.value = candidate
        val file = File(store.file(saved.id).parentFile, "roadbook-v1.json")
        file.writeText("{}")
        fun load() = model.requestSavedRoute(saved, store.restore(saved, store.read(saved.id)))
        assertThrows(RuntimeException::class.java) { load() }
        assertTrue(file.delete())
        assertThrows(IOException::class.java) { load() }
        assertSame(candidate, model.currentCandidate.value)
        assertNull(model.pendingRouteChange.value)
    }

    @Test fun confirmationReplacesResultAndPlannerOnlyAfterAccepting() {
        val saved = store.save(candidate, "Nowa", staged = true)
        val restored = store.restore(saved, store.read(saved.id))
        val model = GeneratorViewModel()
        val previous = candidate.copy(roadbook = null, viaPoints = emptyList())
        val oldStart = model.startPoint.value
        model.currentCandidate.value = previous
        model.selectedTab.value = GeneratorTab.SAVED
        model.requestSavedRoute(saved, restored)
        assertNotNull(model.pendingRouteChange.value)
        model.cancelRouteChange()
        assertSame(previous, model.currentCandidate.value)
        assertSame(oldStart, model.startPoint.value)
        assertEquals(GeneratorTab.SAVED, model.selectedTab.value)
        model.requestSavedRoute(saved, restored)
        model.confirmRouteChange()
        assertSame(restored, model.currentCandidate.value)
        assertEquals(book, model.currentCandidate.value?.roadbook)
        assertEquals(GeneratorTab.ROUTE, model.selectedTab.value)
        assertEquals(points.first(), model.startPoint.value)
        assertEquals(points.last(), model.endPoint.value)
        assertEquals(points[1], model.viaPoints.value.single().point)
        assertTrue(model.generateRoadbook.value)
        assertTrue(model.stagedRouting.value)
        assertTrue(model.allowGravel.value)
        assertTrue(model.allowSchengenCrossings.value)
        model.requestSavedRoute(saved, restored)
        assertNull(model.pendingRouteChange.value)
    }

    @Test fun loadingWithoutRoadbookClearsThePreviousOneAndRestoresLoop() {
        val loop = candidate.copy(end = points.first(), roadPoints = points + points.first(),
            trackPointCount = 4, roadbook = null, loopTargetKm = 25.0)
        val saved = store.save(loop, "Pętla", loopBearing = 270.0)
        val restored = store.restore(saved, store.read(saved.id))
        val model = GeneratorViewModel()
        model.addVia()
        model.currentCandidate.value = candidate
        model.generateRoadbook.value = true
        model.requestSavedRoute(saved, restored)
        model.confirmRouteChange()
        assertNull(model.currentCandidate.value!!.roadbook)
        assertFalse(model.generateRoadbook.value)
        assertTrue(model.loopMode.value)
        assertEquals("25", model.loopDistance.value)
        assertEquals(270.0, model.loopBearing.value, 0.0)
        assertTrue(model.viaPoints.value.isEmpty())
        assertEquals(loop.viaPoints, model.currentCandidate.value!!.viaPoints)
    }

    @Test fun firstLoadNeedsNoConfirmationAndCannotInterruptGeneration() {
        val saved = store.save(candidate, "Trasa")
        val restored = store.restore(saved, store.read(saved.id))
        val model = GeneratorViewModel()
        model.isLoading.value = true
        model.requestSavedRoute(saved, restored)
        assertNull(model.currentCandidate.value)
        model.isLoading.value = false
        model.requestSavedRoute(saved, restored)
        assertNull(model.pendingRouteChange.value)
        assertSame(restored, model.currentCandidate.value)
        assertEquals(GeneratorTab.ROUTE, model.selectedTab.value)
    }
}
