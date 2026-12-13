package pl.example.gpxgenerator

import android.app.Application
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.example.gpxgenerator.generator.RouteCandidate
import pl.example.gpxgenerator.gpx.SavedRoute
import pl.example.gpxgenerator.gpx.SavedRouteStore
import pl.example.gpxgenerator.gpx.SavedTrack
import java.io.File
import java.io.IOException

internal class SavedRoutesViewModel(application: Application) : AndroidViewModel(application) {
    private val store = SavedRouteStore(File(application.noBackupFilesDir, "saved_routes"))
    var busy by mutableStateOf(false)
        private set
    var revision by mutableStateOf(0)
        private set
    var newestId by mutableStateOf<String?>(null)
        private set

    suspend fun list() = withContext(Dispatchers.IO) { store.list() }
    suspend fun track(id: String) = withContext(Dispatchers.IO) { store.read(id) }

    fun open(route: SavedRoute, track: SavedTrack, model: GeneratorViewModel) =
        runOperation("Nie udało się wczytać zapisanej trasy i roadbooka.", { store.restore(route, track) }) {
            if (model.selectedTab.value == GeneratorTab.SAVED) model.requestSavedRoute(route, it)
        }

    fun save(candidate: RouteCandidate, name: String, bearing: Double, onSaved: () -> Unit) =
        runOperation("Nie udało się zapisać trasy.", {
            store.save(candidate, name, loopBearing = bearing)
        }) {
            newestId = it.id
            revision++
            message("Zapisano trasę „${it.name}”.")
            onSaved()
        }

    fun delete(route: SavedRoute) =
        runOperation("Nie udało się usunąć trasy.", { store.delete(route.id) }) {
            revision++
            message("Usunięto trasę.")
        }

    fun export(id: String, uri: Uri) =
        runOperation("Nie udało się zapisać kopii GPX.", {
            val resolver = getApplication<Application>().contentResolver
            store.file(id).inputStream().use { input ->
                val output = resolver.openOutputStream(uri, "wt") ?: throw IOException()
                output.use { input.copyTo(it) }
            }
        }) { message("Zapisano kopię GPX.") }

    private fun <T> runOperation(error: String, action: () -> T, success: (T) -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                success(withContext(Dispatchers.IO) { action() })
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message(error)
            } finally {
                busy = false
            }
        }
    }

    private fun message(text: String) {
        Toast.makeText(getApplication<Application>(), text, Toast.LENGTH_SHORT).show()
    }
}
