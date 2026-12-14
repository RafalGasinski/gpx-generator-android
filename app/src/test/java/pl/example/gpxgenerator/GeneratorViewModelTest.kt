package pl.example.gpxgenerator

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.isActive
import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.ui.MapSelectionMode
import pl.example.gpxgenerator.location.SearchResultAddress

class GeneratorViewModelTest {
    private fun readyRoute(model: GeneratorViewModel): pl.example.gpxgenerator.generator.RouteCandidate {
        val start = requireNotNull(model.startPoint.value)
        val end = requireNotNull(model.endPoint.value)
        return pl.example.gpxgenerator.generator.RouteCandidate(start, end, listOf(start, end),
            pl.example.gpxgenerator.model.RoutePreferences(), 100.0, 2).also {
            model.currentCandidate.value = it
            model.statusMessage.value = "Trasa gotowa"
        }
    }

    @Test fun plannerIsTheLaunchTabAndRouteIsTheResultTab() {
        assertEquals(GeneratorTab.PLANNER, GeneratorViewModel().selectedTab.value)
        assertEquals("Planer", GeneratorTab.PLANNER.label)
        assertEquals("Trasa", GeneratorTab.ROUTE.label)
    }

    @Test fun changingRouteModeWaitsForConfirmationInBothDirections() {
        for (original in listOf(false, true)) {
            val model = GeneratorViewModel()
            model.loopMode.value = original
            val route = readyRoute(model)
            model.requestLoopMode(!original)
            assertEquals(original, model.loopMode.value)
            assertSame(route, model.currentCandidate.value)
            assertEquals("Trasa gotowa", model.statusMessage.value)
            assertNotNull(model.pendingRouteChange.value)
            model.confirmRouteChange()
            assertEquals(!original, model.loopMode.value)
            assertNull(model.currentCandidate.value)
            assertNull(model.pendingRouteChange.value)
        }
    }

    @Test fun cancellingAnEditPreservesRoutePinsAndSettings() {
        val model = GeneratorViewModel()
        val route = readyRoute(model)
        val point = model.startPoint.value
        model.requestRouteChange {
            model.startPoint.value = GeoPoint(51.0, 21.0)
            model.allowGravel.value = true
        }
        model.cancelRouteChange()
        model.confirmRouteChange()
        assertSame(route, model.currentCandidate.value)
        assertEquals(point, model.startPoint.value)
        assertFalse(model.allowGravel.value)
    }

    @Test fun confirmationAppliesTheOriginalEditOnceThenAllowsFurtherEditing() {
        val model = GeneratorViewModel()
        readyRoute(model)
        var actions = 0
        model.requestRouteChange { actions++; model.allowGravel.value = true }
        assertEquals(0, actions)
        assertFalse(model.allowGravel.value)
        model.confirmRouteChange()
        model.confirmRouteChange()
        assertEquals(1, actions)
        assertTrue(model.allowGravel.value)
        assertNull(model.currentCandidate.value)
        model.requestRouteChange { actions++ }
        assertEquals(2, actions)
        assertNull(model.pendingRouteChange.value)
    }

    @Test fun selectingTheCurrentModeOrViewingPinsDoesNotDiscardTheResult() {
        val model = GeneratorViewModel()
        val route = readyRoute(model)
        model.requestLoopMode(false)
        model.selectRoutePoint(MapSelectionMode.SET_END)
        model.selectedTab.value = GeneratorTab.ROUTE
        assertSame(route, model.currentCandidate.value)
        assertNull(model.pendingRouteChange.value)
    }

    @Test fun noResultMeansImmediateModeChangeWithoutWarning() {
        val model = GeneratorViewModel()
        model.requestLoopMode(true)
        assertTrue(model.loopMode.value)
        assertNull(model.pendingRouteChange.value)
        model.requestLoopMode(false)
        assertFalse(model.loopMode.value)
    }

    @Test fun staleConfirmationCannotDeleteAReplacementResult() {
        val model = GeneratorViewModel()
        readyRoute(model)
        var changed = false
        model.requestRouteChange { changed = true }
        val newer = requireNotNull(model.currentCandidate.value).copy(estimatedDistanceKm = 101.0)
        model.currentCandidate.value = newer
        model.confirmRouteChange()
        assertFalse(changed)
        assertSame(newer, model.currentCandidate.value)
    }

    @Test fun generatingRouteCannotBeEditedThroughTheConfirmationGate() {
        val model = GeneratorViewModel()
        val route = readyRoute(model)
        model.isLoading.value = true
        var changed = false
        model.requestRouteChange { changed = true }
        model.requestLoopMode(true)
        assertFalse(changed)
        assertFalse(model.loopMode.value)
        assertNull(model.pendingRouteChange.value)
        assertSame(route, model.currentCandidate.value)
    }

    @Test fun pendingEditSurvivesScreenRecreationWithTheRetainedViewModel() {
        val store = ViewModelStore()
        try {
            val old = ViewModelProvider(store, factory)[GeneratorViewModel::class.java]
            val route = readyRoute(old)
            old.requestLoopMode(true)
            val recreated = ViewModelProvider(store, factory)[GeneratorViewModel::class.java]
            assertNotNull(recreated.pendingRouteChange.value)
            assertSame(route, recreated.currentCandidate.value)
            recreated.cancelRouteChange()
            assertFalse(recreated.loopMode.value)
            assertSame(route, recreated.currentCandidate.value)
        } finally { store.clear() }
    }

    @Test fun selectingRoutePointRequestsItsExistingPinOnMap() {
        val model = GeneratorViewModel()
        model.selectRoutePoint(MapSelectionMode.SET_END)
        assertEquals(model.endPoint.value, model.mapFocusRequest.value)
        model.mapFocusRequest.value = null
        model.selectRoutePoint(MapSelectionMode.SET_START)
        assertEquals(model.startPoint.value, model.mapFocusRequest.value)
        assertEquals(MapSelectionMode.SET_START, model.mapSelectionMode.value)
        model.startPoint.value = null
        model.selectRoutePoint(MapSelectionMode.SET_START)
        assertNull(model.mapFocusRequest.value)
    }

    @Test(timeout = 5000) fun viaSuggestionsStayWithTheirPointWhenReorderedAndClearWhenSelected() = kotlinx.coroutines.runBlocking {
        val model = GeneratorViewModel()
        val a = model.addVia()!!
        val b = model.addVia()!!
        val first = model.viaSearch(a)
        val second = model.viaSearch(b)
        val kielce = SearchResultAddress("Kielce", GeoPoint(50.86, 20.62))
        val radom = SearchResultAddress("Radom", GeoPoint(51.40, 21.14))
        first.search(this, "Kielce", false) { listOf(kielce) }
        second.search(this, "Radom", false) { listOf(radom) }
        kotlinx.coroutines.yield()
        model.moveVia(b, -1)
        assertSame(first, model.viaSearch(a))
        assertSame(second, model.viaSearch(b))
        assertEquals(listOf(kielce), first.results)
        assertEquals(listOf(radom), second.results)
        model.setViaPoint(a, kielce.point, kielce.displayName)
        model.selectVia(a)
        assertTrue(first.results.isEmpty())
        assertEquals(listOf(radom), second.results)
        assertEquals(kielce.point, model.mapFocusRequest.value)
        model.editViaQuery(b, "Rado")
        assertTrue(second.results.isEmpty())
        assertNull(model.viaPoints.value.first { it.id == b }.point)
    }

    @Test(timeout = 5000) fun removedViaCannotReceiveAnOldProviderResult() = kotlinx.coroutines.runBlocking {
        val model = GeneratorViewModel()
        val id = model.addVia()!!
        val search = model.viaSearch(id)
        val started = kotlinx.coroutines.CompletableDeferred<Unit>()
        val release = kotlinx.coroutines.CompletableDeferred<Unit>()
        val returned = kotlinx.coroutines.CompletableDeferred<Unit>()
        search.search(this, "Kielce", false) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                started.complete(Unit)
                release.await()
                returned.complete(Unit)
                listOf(SearchResultAddress("Kielce", GeoPoint(50.86, 20.62)))
            }
        }
        started.await()
        model.removeVia(id)
        release.complete(Unit)
        returned.await()
        kotlinx.coroutines.yield()
        assertTrue(search.results.isEmpty())
        assertTrue(model.viaPoints.value.isEmpty())
    }

    @Test fun stageRequirementEnablesAutomaticSplitsAndRetainsManualVia() {
        val model = GeneratorViewModel()
        model.selectedTab.value = GeneratorTab.ROUTE
        model.useStagedRouting()
        assertTrue(model.stagedRouting.value)
        assertEquals(GeneratorTab.PLANNER, model.selectedTab.value)
        assertTrue(model.viaPoints.value.isEmpty())
        assertTrue(model.automaticStages)
        model.addVia()
        val id = model.viaPoints.value.single().id
        model.setViaPoint(id, GeoPoint(50.86, 20.62), "Kielce")
        model.useStagedRouting()
        assertEquals(listOf(id), model.viaPoints.value.map { it.id })
        assertNotNull(model.viaPoints.value.single().point)
    }

    @Test fun changingTheRouteCancelsAPendingResourceConfirmation() {
        val model = GeneratorViewModel()
        val assessment = pl.example.gpxgenerator.memory.RouteResourcePolicy.assess(1_600_000, 170_000, 512L * 1048576)
        val pending = RouteResourceConfirmation(assessment, true)
        model.resourceConfirmation.value = pending
        model.resourceLimit.value = pl.example.gpxgenerator.memory.RouteResourcesException(assessment)
        model.invalidateRoute()
        assertTrue(pending.response.isCompleted)
        assertNull(model.resourceLimit.value)
    }

    private val factory = object : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            modelClass.cast(GeneratorViewModel())!!
    }

    @Test
    fun `new screen owner using retained store sees the same form and active task scope`() {
        val store = ViewModelStore()
        try {
            val oldScreen = ViewModelProvider(store, factory)[GeneratorViewModel::class.java]
            oldScreen.startPoint.value = GeoPoint(49.1, 20.2)
            oldScreen.startQuery.value = "Wybrany start"
            assertFalse(oldScreen.generateRoadbook.value)
            oldScreen.generateRoadbook.value = true
            oldScreen.stagedRouting.value = true
            oldScreen.loopMode.value = true
            oldScreen.loopDistance.value = "75"
            oldScreen.loopBearing.value = 225.0
            oldScreen.isLoading.value = true
            oldScreen.liveProgressText.value = "Zapis cache"
            oldScreen.useOfflineRoads.value = true
            oldScreen.isImportingMap.value = true
            oldScreen.importProgress.value = "Kopiowanie mapy: 100 MB"
            val viaId = oldScreen.addVia()!!
            oldScreen.setViaPoint(viaId, GeoPoint(49.5,20.0), "Via z mapy")
            val taskScope = oldScreen.taskScope

            val newScreen = ViewModelProvider(store, factory)[GeneratorViewModel::class.java]
            assertSame(oldScreen, newScreen)
            assertSame(taskScope, newScreen.taskScope)
            assertTrue(taskScope.isActive)
            assertTrue(newScreen.isLoading.value)
            assertEquals(GeoPoint(49.1, 20.2), newScreen.startPoint.value)
            assertEquals("Wybrany start", newScreen.startQuery.value)
            assertTrue(newScreen.generateRoadbook.value)
            assertTrue(newScreen.stagedRouting.value)
            assertTrue(newScreen.loopMode.value)
            assertEquals("75", newScreen.loopDistance.value)
            assertEquals(225.0, newScreen.loopBearing.value, 0.0)
            assertEquals("Zapis cache", newScreen.liveProgressText.value)
            assertTrue(newScreen.useOfflineRoads.value)
            assertTrue(newScreen.isImportingMap.value)
            assertEquals("Kopiowanie mapy: 100 MB", newScreen.importProgress.value)
            assertEquals(viaId, newScreen.selectedViaId.value)
            assertEquals(MapSelectionMode.SET_VIA, newScreen.mapSelectionMode.value)
            assertEquals(GeoPoint(49.5,20.0), newScreen.viaPoints.value.single().point)
        } finally { store.clear() }
    }

    @Test
    fun `finishing owner cancels the retained scope`() {
        val store = ViewModelStore()
        val model = ViewModelProvider(store, factory)[GeneratorViewModel::class.java]
        val scope = model.taskScope
        assertTrue(scope.isActive)
        store.clear()
        assertFalse(scope.isActive)
    }

    @Test fun `five vias are allowed and sixth does not alter the itinerary`() {
        val model = GeneratorViewModel()
        val ids = List(5) { model.addVia()!! }
        assertNull(model.addVia())
        assertEquals(ids, model.viaPoints.value.map { it.id })
    }

    @Test fun `reordering and moving a pin keep stable identity and order`() {
        val model = GeneratorViewModel()
        val first = model.addVia()!!
        val second = model.addVia()!!
        model.selectVia(first)
        model.moveVia(first, 1)
        model.setViaPoint(first, GeoPoint(49.1,20.1))
        assertEquals(listOf(second,first), model.viaPoints.value.map { it.id })
        assertEquals(first, model.selectedViaId.value)
        assertNull(model.viaPoints.value.first().point)
        assertEquals(GeoPoint(49.1,20.1), model.viaPoints.value.last().point)
    }

    @Test fun `late search cannot restore removed via or overwrite an edited point`() {
        val model = GeneratorViewModel()
        val id = model.addVia()!!
        model.editViaQuery(id,"Kraków")
        val request = model.beginViaSearch(id)!!
        model.editViaQuery(id,"Żywiec")
        val results = listOf(SearchResultAddress("Kraków",GeoPoint(50.0,20.0)))
        assertFalse(model.finishViaSearch(id,request.revision,results))
        assertEquals("Żywiec",model.viaPoints.value.single().query)
        assertTrue(model.viaPoints.value.single().results.isEmpty())
        model.removeVia(id)
        val replacement = model.addVia()!!
        assertNotEquals(id,replacement)
        assertFalse(model.finishViaSearch(id,request.revision,results))
        assertNull(model.viaPoints.value.single().point)
    }

    @Test fun `selected removed via falls back to meta and clearing removes all stops`() {
        val model = GeneratorViewModel()
        val id = model.addVia()!!
        model.removeVia(id)
        assertNull(model.selectedViaId.value)
        assertEquals(MapSelectionMode.SET_END,model.mapSelectionMode.value)
        model.addVia()
        model.clearViaPoints()
        assertTrue(model.viaPoints.value.isEmpty())
        assertEquals(MapSelectionMode.SET_START,model.mapSelectionMode.value)
    }
}
