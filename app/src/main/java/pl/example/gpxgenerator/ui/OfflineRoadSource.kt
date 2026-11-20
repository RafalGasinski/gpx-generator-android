package pl.example.gpxgenerator.ui

import android.content.Context
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import pl.example.gpxgenerator.GeneratorViewModel
import pl.example.gpxgenerator.offline.packs.RoadPackStore
import android.content.Intent
import android.net.Uri
import java.io.File
import java.io.IOException

@Composable
fun OfflineRoadSource(model: GeneratorViewModel, onSourceChanged: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext
    val store = remember(app) { RoadPackStore(File(app.filesDir, "road_packs")) }
    val settings = remember(app) { app.getSharedPreferences("road_source", Context.MODE_PRIVATE) }
    val scope = model.taskScope
    val busy = model.isLoading.value || model.isImportingMap.value || model.isClearingCache.value

    LaunchedEffect(Unit) {
        if (!model.roadSourceInitialized.value) {
            model.offlinePacks.value = withContext(Dispatchers.IO) { store.packs() }
            model.useOfflineRoads.value = settings.getBoolean("offline_packs", false)
            model.roadSourceInitialized.value = true
        }
    }

    fun selectOffline(value: Boolean) {
        model.useOfflineRoads.value = value
        settings.edit().putBoolean("offline_packs", value).apply()
        onSourceChanged()
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            model.isImportingMap.value = true
            model.importProgress.value = "Kopiowanie paczki OSM..."
            onSourceChanged()
            try {
                val importContext = currentCoroutineContext()
                val imported = withContext(Dispatchers.IO) {
                    val name = app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0) else null
                    } ?: throw IOException("Nie można odczytać nazwy paczki")
                    app.contentResolver.openInputStream(uri)?.use { stream ->
                        var reportedMb = -1L
                        store.import(name, stream) { bytes ->
                            importContext.ensureActive()
                            val mb = bytes / (1024 * 1024)
                            if (mb != reportedMb) {
                                reportedMb = mb
                                model.importProgress.value = "Import paczki OSM: $mb MB"
                            }
                        }
                    } ?: throw IOException("Nie można otworzyć paczki")
                }
                selectOffline(true)
                model.isError.value = false
                model.statusMessage.value = "Dodano paczkę: ${imported.name}. Możesz wyznaczyć trasę bez pobierania dróg z Overpass."
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                model.isError.value = true
                model.statusMessage.value = "Nie udało się zaimportować paczki: ${e.message}"
            } finally {
                model.offlinePacks.value = withContext(NonCancellable + Dispatchers.IO) { store.packs() }
                model.isImportingMap.value = false
            }
        }
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Źródło danych drogowych", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !model.useOfflineRoads.value, onClick = { selectOffline(false) },
                    enabled = !busy, label = { Text("Overpass") })
                FilterChip(selected = model.useOfflineRoads.value, onClick = { selectOffline(true) },
                    enabled = !busy, label = { Text("Paczki OSM offline") })
            }
            if (model.useOfflineRoads.value) {
                Text("Dodaj paczkę dróg .gpxroads obejmującą trasę. Aplikacja zachowa własną kopię. " +
                    "Brak danych nie uruchomi pobierania z sieci.",
                    style = MaterialTheme.typography.bodySmall)
                Text("Podkład mapy i wyszukiwanie miejsc nadal mogą korzystać z internetu.",
                    style = MaterialTheme.typography.bodySmall)
                model.offlinePacks.value.forEach { map ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${map.name} (%.1f MB)".format(map.sizeBytes / (1024.0 * 1024)),
                            modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton(enabled = !busy, onClick = {
                            scope.launch {
                                model.isImportingMap.value = true
                                model.importProgress.value = "Usuwanie paczki..."
                                try {
                                    withContext(Dispatchers.IO) { store.remove(map) }
                                    onSourceChanged()
                                } catch (e: Exception) {
                                    if (e is CancellationException) throw e
                                    model.isError.value = true
                                    model.statusMessage.value = "Nie udało się usunąć kopii: ${e.message}"
                                } finally {
                                    model.offlinePacks.value = withContext(NonCancellable + Dispatchers.IO) { store.packs() }
                                    model.isImportingMap.value = false
                                }
                            }
                        }) { Text("Usuń paczkę") }
                    }
                }
                if (model.offlinePacks.value.isEmpty()) Text("Nie dodano jeszcze paczek dróg.")
                OutlinedButton(enabled = !busy, onClick = { picker.launch(arrayOf("*/*")) }) {
                    Text("Dodaj paczkę .gpxroads")
                }
                if (model.isImportingMap.value) Text(model.importProgress.value)
                TextButton(onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.openstreetmap.org/copyright")))
                }) { Text("© OpenStreetMap contributors · ODbL") }
            }
        }
    }
}
