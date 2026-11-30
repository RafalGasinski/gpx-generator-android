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
