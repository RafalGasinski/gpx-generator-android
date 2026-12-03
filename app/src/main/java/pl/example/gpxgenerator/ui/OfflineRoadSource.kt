package pl.example.gpxgenerator.ui

import android.content.Context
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

@Composable
fun OfflineRoadSource(model: GeneratorViewModel, onSourceChanged: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext
    val store = remember(app) { RoadPackStore(File(app.filesDir, "road_packs")) }
    val settings = remember(app) { app.getSharedPreferences("road_source", Context.MODE_PRIVATE) }
    val scope = model.taskScope
    val busy = model.isLoadingCatalog.value || model.isLoading.value || model.isImportingMap.value || model.isClearingCache.value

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
                Text("Wybierz regiony z listy i pobierz je na telefon. Zainstalowane dane działają offline. " +
                    "Wyznaczanie trasy nie pobiera brakujących regionów automatycznie.",
                    style = MaterialTheme.typography.bodySmall)
                Text("Podkład mapy i wyszukiwanie miejsc nadal mogą korzystać z internetu.",
                    style = MaterialTheme.typography.bodySmall)
                RegionDownloads(model, store, onSourceChanged = onSourceChanged, onInstalled = { selectOffline(true) })
                model.offlinePacks.value.forEach { map ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${map.name} (%.1f MB)".format(map.sizeBytes / 1_000_000.0),
                            modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton(enabled = !busy, onClick = {
                            scope.launch {
                                model.isImportingMap.value = true
                                model.importProgress.value = "Usuwanie paczki..."
                                try {
                                    withContext(Dispatchers.IO) { store.remove(map) }
                                    model.installedCatalogPacks.value = model.installedCatalogPacks.value.filterNot { id -> map.file.name == "download-$id.gpxroads" }.toSet()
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
                if (model.offlinePacks.value.isEmpty()) Text("Nie pobrano jeszcze regionów.")
                if (model.isImportingMap.value) Text(model.importProgress.value)
                TextButton(onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.openstreetmap.org/copyright")))
                }) { Text("© OpenStreetMap contributors · ODbL") }
            }
        }
    }
}
