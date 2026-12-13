package pl.example.gpxgenerator.ui

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import pl.example.gpxgenerator.GeneratorViewModel
import pl.example.gpxgenerator.offline.packs.RoadPackStore
import pl.example.gpxgenerator.offline.packs.catalogId
import android.content.Intent
import android.net.Uri

@Composable
fun OfflineRoadSource(model: GeneratorViewModel, store: RoadPackStore, onSourceChanged: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext
    val settings = remember(app) { app.getSharedPreferences("road_source", Context.MODE_PRIVATE) }
    val scope = model.taskScope
    val busy = !model.roadSourceInitialized.value || model.isLoadingCatalog.value || model.isLoading.value || model.isImportingMap.value || model.isClearingCache.value
    var confirmRemoveAll by rememberSaveable { mutableStateOf(false) }

    if (confirmRemoveAll) AlertDialog(
        onDismissRequest = { confirmRemoveAll = false },
        title = { Text("Usunąć wszystkie mapy?") },
        text = { Text("Pobrane mapy drogowe zostaną usunięte z telefonu. Aby ponownie wyznaczać trasy offline, pobierz wybrane regiony." +
            if (model.currentCandidate.value != null) " Bieżący wynik trasy również zostanie usunięty z podglądu. Możesz go wcześniej zapisać jako GPX." else "") },
        confirmButton = { TextButton(enabled = !busy, onClick = {
            confirmRemoveAll = false
            if (!busy) {
                model.isImportingMap.value = true
                model.importProgress.value = "Usuwanie wszystkich map…"
                onSourceChanged()
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { store.removeAll() }
                        model.hasRoadPackUpdates.value = false
                        model.isError.value = false
                        model.statusMessage.value = "Usunięto wszystkie pobrane mapy."
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        model.isError.value = true
                        model.statusMessage.value = "Nie udało się usunąć wszystkich map: ${e.message}"
                    } finally {
                        try {
                            val (remaining, release) = withContext(NonCancellable + Dispatchers.IO) {
                                store.packs() to store.release()
                            }
                            model.offlinePacks.value = remaining
                            model.installedRoadRelease.value = release
                            model.installedCatalogPacks.value = model.installedCatalogPacks.value
                                .intersect(remaining.map { it.catalogId }.toSet())
                        } finally {
                            model.isImportingMap.value = false
                        }
                    }
                }
            }
        }) { Text("Usuń wszystkie mapy") } },
        dismissButton = { TextButton(onClick = { confirmRemoveAll = false }) { Text("Anuluj") } }
    )

    fun selectOffline(value: Boolean) {
        if (value == model.useOfflineRoads.value) return
        if (model.currentCandidate.value != null) {
            model.requestRouteChange("Zmiana źródła danych drogowych") { selectOffline(value) }
            return
        }
        model.useOfflineRoads.value = value
        settings.edit().putBoolean("offline_packs", value).apply()
        onSourceChanged()
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Źródło danych drogowych", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !model.useOfflineRoads.value, onClick = { selectOffline(false) },
                    enabled = !busy, label = { Text("Online") })
                FilterChip(selected = model.useOfflineRoads.value, onClick = { selectOffline(true) },
                    enabled = !busy, label = { Text("Offline") })
            }
            if (model.useOfflineRoads.value) {
                Text("Wybierz regiony z listy i pobierz je na telefon. Zainstalowane dane działają offline. " +
                    "Wyznaczanie trasy nie pobiera brakujących regionów automatycznie.",
                    style = MaterialTheme.typography.bodySmall)
                Text("Podkład mapy i wyszukiwanie miejsc nadal mogą korzystać z internetu.",
                    style = MaterialTheme.typography.bodySmall)
                val installed = model.offlinePacks.value
                var showFiles by rememberSaveable { mutableStateOf(false) }
                if (installed.isEmpty()) {
                    Text("Brak pobranych map.")
                } else {
                    Text("Mapy na telefonie · %.1f MB".format(installed.sumOf { it.sizeBytes } / 1_000_000.0),
                        style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = { showFiles = !showFiles }) {
                        Text(if (showFiles) "Ukryj pobrane mapy" else "Pokaż pobrane mapy (${installed.size})")
                    }
                    TextButton(enabled = !busy, onClick = { confirmRemoveAll = true }) {
                        Text("Usuń wszystkie mapy", color = MaterialTheme.colorScheme.error)
                    }
                }
                if (showFiles && installed.isNotEmpty()) InstalledPackList(installed, model.roadCatalog.value, busy) { map ->
                    model.requestRouteChange("Usunięcie paczki mapy") {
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
                    }
                }
                RegionDownloads(model, store, onSourceChanged = onSourceChanged, onInstalled = { selectOffline(true) })
                if (model.isImportingMap.value) Text(model.importProgress.value)
                TextButton(onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.openstreetmap.org/copyright")))
                }) { Text("© OpenStreetMap contributors · ODbL") }
            }
        }
    }
}
