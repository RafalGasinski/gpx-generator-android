package pl.example.gpxgenerator

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.isActive
import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.model.GeoPoint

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
            oldScreen.isLoading.value = true
            oldScreen.liveProgressText.value = "Zapis cache"
            oldScreen.useOfflineRoads.value = true
            oldScreen.isImportingMap.value = true
            oldScreen.importProgress.value = "Kopiowanie mapy: 100 MB"
            val taskScope = oldScreen.taskScope

            val newScreen = ViewModelProvider(store, factory)[GeneratorViewModel::class.java]
            assertSame(oldScreen, newScreen)
            assertSame(taskScope, newScreen.taskScope)
            assertTrue(taskScope.isActive)
            assertTrue(newScreen.isLoading.value)
            assertEquals(GeoPoint(49.1, 20.2), newScreen.startPoint.value)
            assertEquals("Wybrany start", newScreen.startQuery.value)
            assertEquals("Zapis cache", newScreen.liveProgressText.value)
            assertTrue(newScreen.useOfflineRoads.value)
            assertTrue(newScreen.isImportingMap.value)
            assertEquals("Kopiowanie mapy: 100 MB", newScreen.importProgress.value)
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
}
