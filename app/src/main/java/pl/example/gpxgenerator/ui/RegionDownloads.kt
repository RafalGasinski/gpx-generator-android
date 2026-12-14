package pl.example.gpxgenerator.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import pl.example.gpxgenerator.generator.LoopRoutePlanner
import pl.example.gpxgenerator.generator.AutomaticStages
import pl.example.gpxgenerator.generator.StageTarget
import pl.example.gpxgenerator.network.RoadBounds
import pl.example.gpxgenerator.GeneratorViewModel
import pl.example.gpxgenerator.borders.CountryBoundaryAssets
import pl.example.gpxgenerator.offline.packs.*
import java.io.File

/** Keep checksum checks tied to changed files/catalog rather than visits to the Maps tab. */
@Composable
fun ObserveInstalledRegions(model: GeneratorViewModel) {
    val app = LocalContext.current.applicationContext
    val directory = remember(app) { File(app.filesDir, "road_packs") }
    val client = remember(app) { RoadPackDownloadClient(File(app.cacheDir, "road_pack_downloads")) }
    LaunchedEffect(model.offlinePacks.value, model.roadCatalog.value, model.roadCatalogGeneration.value, model.isImportingMap.value) {
        val catalog = model.roadCatalog.value
        model.roadCatalogChecked.value = false
        if (catalog != null && !model.isImportingMap.value) {
            try {
                val job = currentCoroutineContext()
                val (ids, release, updates) = withContext(Dispatchers.IO) {
                    val store = RoadPackStore(directory)
                    val installed = store.packs()
                    val ids = catalog.packs.filter { client.installed(it, directory) { job.ensureActive() } }.map { it.id }.toSet()
                    var release = store.release()
                    val updates = catalog.hasUpdates(installed, ids, release)
                    if (release == null && !updates && installed.isNotEmpty()) {
                        store.identifyRelease(catalog.release)
                        release = catalog.release
                    }
                    Triple(ids, release, updates)
                }
                model.installedCatalogPacks.value = ids
                model.installedRoadRelease.value = release
                model.hasRoadPackUpdates.value = updates
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                model.catalogError.value = "Nie udało się sprawdzić aktualizacji map: ${e.message}"
            }
            model.roadCatalogChecked.value = true
        }
    }
}

@Composable
fun RegionDownloads(model: GeneratorViewModel, store: RoadPackStore,
                    onSourceChanged: () -> Unit, onInstalled: () -> Unit) {
    val app = LocalContext.current.applicationContext
    val directory = remember(app) { File(app.filesDir,"road_packs") }
    val client = remember(app) { RoadPackDownloadClient(File(app.cacheDir,"road_pack_downloads")) }
    val busy = !model.roadSourceInitialized.value || (model.roadCatalog.value != null && !model.roadCatalogChecked.value) || model.isLoading.value || model.isImportingMap.value || model.isClearingCache.value || model.isLoadingCatalog.value
    val scope = model.taskScope

    fun loadCatalog(forceCheck: Boolean = false) {
        if (model.isLoadingCatalog.value || model.isImportingMap.value) return
        scope.launch {
            model.isLoadingCatalog.value = true
            model.catalogError.value = null
            try {
                val job = currentCoroutineContext()
                val catalog = withContext(Dispatchers.IO) {
                    client.catalog { job.ensureActive() }.also { saveCatalogRegions(app, it) }
                }
                if (forceCheck || model.roadCatalog.value != catalog || !model.roadCatalogChecked.value) {
                    model.installedCatalogPacks.value = emptySet()
                    model.roadCatalogChecked.value = false
                    model.roadCatalog.value = catalog
                    model.roadCatalogGeneration.value++
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                model.catalogError.value = e.message ?: "Nie udało się pobrać regionów"
            } finally { model.isLoadingCatalog.value = false }
        }
    }

    fun download(packs: List<RemoteRoadPack>) {
        val catalog = model.roadCatalog.value ?: return
        if (model.isImportingMap.value || model.isLoading.value || model.isClearingCache.value ||
            model.isLoadingCatalog.value || !model.roadCatalogChecked.value) return
        if (packs.any { it !in catalog.packs }) {
            model.catalogError.value = "Lista map została odświeżona. Wybierz region ponownie."
            return
        }
        val targets = catalog.updatePacks(model.offlinePacks.value, packs)
        if (targets.isEmpty()) return
        if (model.currentCandidate.value != null) {
            model.requestRouteChange("Instalacja lub aktualizacja map") { download(packs) }
            return
        }
        model.isImportingMap.value = true
        val task = scope.launch {
            model.importProgress.value = "Przygotowanie aktualizacji map…"
            onSourceChanged()
            try {
                val job = currentCoroutineContext()
                withContext(Dispatchers.IO) {
                    val inputs = ArrayList<Pair<RemoteRoadPack, File>>()
                    val downloads = ArrayList<File>()
                    for ((index, pack) in targets.withIndex()) {
                        job.ensureActive()
                        val existing = File(directory, pack.fileName)
                        val file = if (client.installed(pack, directory) { job.ensureActive() }) existing else {
                            var lastPercent = -1
                            client.download(pack, checkpoint = { job.ensureActive() }) { bytes ->
                                job.ensureActive()
                                val percent = (bytes * 100 / pack.sizeBytes).toInt()
                                if (percent != lastPercent) {
                                    lastPercent = percent
                                    model.regionDownloadFraction.value = bytes.toFloat() / pack.sizeBytes
                                    model.importProgress.value = "Pobieranie map · ${index + 1}/${targets.size} · $percent%"
                                }
                            }.also { downloads.add(it) }
                        }
                        inputs.add(pack to file)
                    }
                    model.regionDownloadFraction.value = null
                    model.importProgress.value = "Sprawdzanie i instalowanie nowego zestawu map…"
                    store.replaceAll(catalog.release, inputs) { job.ensureActive() }
                    downloads.forEach { it.delete() }
                }
                model.installedRoadRelease.value = catalog.release
                model.hasRoadPackUpdates.value = false
                model.installedCatalogPacks.value = targets.map { it.id }.toSet()
                onInstalled()
                model.isError.value = false
                model.statusMessage.value = "Mapy gotowe do trasowania offline · ${catalog.release}"
            } catch (e: Exception) {
                if (e is CancellationException || !currentCoroutineContext().isActive) {
                    model.isError.value = false
                    model.statusMessage.value = "Pobieranie przerwane. Zweryfikowane fragmenty wykorzystamy przy kolejnej próbie."
                } else {
                    model.isError.value = true
                    model.statusMessage.value = "Nie udało się zaktualizować map: ${e.message}"
                }
            } finally {
                try {
                    model.offlinePacks.value = withContext(NonCancellable + Dispatchers.IO) { store.packs() }
                } finally {
                    model.isImportingMap.value = false
                    model.regionDownloadFraction.value = null
                    model.cancelRegionDownload = null
                }
            }
        }
        model.cancelRegionDownload = { task.cancel(); client.cancel() }
    }

    var pendingDownload by remember { mutableStateOf<List<RemoteRoadPack>?>(null) }
    fun requestDownload(packs: List<RemoteRoadPack>) {
        val catalog = model.roadCatalog.value ?: return
        if (packs.any { it !in catalog.packs }) {
            model.catalogError.value = "Lista map została odświeżona. Wybierz region ponownie."
            return
        }
        if (model.hasRoadPackUpdates.value) pendingDownload = packs else download(packs)
    }
    pendingDownload?.let { requested ->
        val catalog = model.roadCatalog.value
        if (catalog != null) {
            val bytes = catalog.updatePacks(model.offlinePacks.value, requested)
                .filter { it.id !in model.installedCatalogPacks.value }.sumOf { it.sizeBytes }
            AlertDialog(onDismissRequest = { pendingDownload = null },
                title = { Text("Pobierz aktualne mapy") },
                text = { Text("Dostępne jest nowe wydanie. Pobrane obszary zostaną zaktualizowane wraz z wybranymi mapami. " +
                    "Do pobrania %.1f MB. Nowe mapy zastąpią obecne po sprawdzeniu kompletnego zestawu.".format(bytes / 1_000_000.0)) },
                confirmButton = { TextButton(onClick = { pendingDownload = null; download(requested) }) { Text("Pobierz") } },
                dismissButton = { TextButton(onClick = { pendingDownload = null }) { Text("Anuluj") } })
        }
    }
    LaunchedEffect(Unit) {
        if (!model.isLoadingCatalog.value) loadCatalog()
    }

    val routeBounds = runCatching {
        val start = requireNotNull(model.startPoint.value) { "Wybierz punkt startowy na mapie lub z wyników wyszukiwania." }
        if (model.loopMode.value) {
            val distance = model.loopDistance.value.trim().replace(',', '.').toDoubleOrNull()
                ?: throw IllegalArgumentException("Wpisz długość pętli.")
            listOf(LoopRoutePlanner.plan(start,distance,model.loopBearing.value).bounds)
        } else {
            val end = requireNotNull(model.endPoint.value) { "Wybierz punkt końcowy na mapie lub z wyników wyszukiwania." }
            val via = model.viaPoints.value.mapIndexed { i,point -> requireNotNull(point.point) { "Ustaw Via ${i+1}." } }
            if (model.stagedRouting.value) {
                val targets = if (model.automaticStages)
                    AutomaticStages.plan(start, via, end, Runtime.getRuntime().maxMemory())
                else (via + end).map { StageTarget(it) }
                val estimates = targets.mapIndexed { i, target ->
                    val previous = targets.getOrNull(i - 1)
                    target.boundsFrom(previous?.point ?: start, previous?.helper == true)
                }
                (estimates + listOfNotNull(model.missingStageArea.value)).distinct()
            } else listOf(RoadBounds.around(listOf(start)+via+end))
        }
    }

    val bounds = routeBounds.getOrNull()
    val start = model.startPoint.value
    val schengen = model.allowSchengenCrossings.value
    val catalog = model.roadCatalog.value
    val installed = model.offlinePacks.value
    val installedIds = model.installedCatalogPacks.value
    val show = model.showRoutePackSuggestion.value
    var requestCatalog by rememberSaveable { mutableStateOf(false) }
    var showRegions by rememberSaveable { mutableStateOf(false) }
    var suggestion by remember(show, start, bounds, schengen, catalog, installed, installedIds) {
        mutableStateOf<Result<RoutePackSelection>?>(null)
    }
    LaunchedEffect(show, start, bounds, schengen, catalog, installed, installedIds) {
        if (show && start != null && bounds != null) {
            suggestion = withContext(Dispatchers.IO) {
                runCatching {
                    val areas = installed.flatMap { it.coveredBounds }
                    val policy = if (bounds.all { RoadPackReader.covers(it, areas) }) null
                        else CountryBoundaryAssets.policy(app, start, schengen)
                    RoadPackSelector.selectAreas(bounds, catalog, installedIds, areas, policy)
                }
            }
        }
    }
    LaunchedEffect(requestCatalog, suggestion, bounds) {
        if (requestCatalog && (bounds == null || suggestion != null)) {
            requestCatalog = false
            if (suggestion?.getOrNull()?.installedCoverage == false && catalog == null &&
                !model.isLoadingCatalog.value) loadCatalog()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (model.hasRoadPackUpdates.value && catalog != null && model.roadCatalogChecked.value) {
            val targets = catalog.updatePacks(installed, emptyList())
            val bytes = targets.filter { it.id !in installedIds }.sumOf { it.sizeBytes }
            Text("Dostępna aktualizacja map", style = MaterialTheme.typography.titleMedium)
            Text("Wydanie ${catalog.release} · %.1f MB do pobrania".format(bytes / 1_000_000.0),
                style = MaterialTheme.typography.bodySmall)
            Button(enabled = !busy && targets.isNotEmpty(), onClick = { download(emptyList()) }) {
                Text("Zaktualizuj pobrane mapy")
            }
        } else if (installed.isNotEmpty() && model.roadCatalogChecked.value && model.catalogError.value == null) {
            Text("Mapy aktualne", style = MaterialTheme.typography.bodyMedium)
        }
        model.installedRoadRelease.value?.let {
            Text("Zainstalowane wydanie · $it", style = MaterialTheme.typography.bodySmall)
        }
        OutlinedButton(enabled = !busy, onClick = {
            model.showRoutePackSuggestion.value = true
            requestCatalog = true
        }) { Text("Dobierz dane do aktualnej trasy") }
        if (show) {
            val selection = suggestion?.getOrNull()
            val error = routeBounds.exceptionOrNull() ?: suggestion?.exceptionOrNull()
            if (error != null) Text(error.message ?: "Nie udało się sprawdzić pokrycia trasy.",
                style = MaterialTheme.typography.bodySmall)
            else if (selection == null) Text("Sprawdzanie pokrycia trasy…", style = MaterialTheme.typography.bodySmall)
            else {
                when {
                    selection.installedCoverage -> Text(if (model.stagedRouting.value && !model.loopMode.value)
                        "Masz dane dla planowanych etapów. Dopasowanie do dróg może zmienić potrzebny obszar."
                        else "Masz dane dla całego obszaru tej trasy.", style = MaterialTheme.typography.bodySmall)
                    catalog == null -> Unit
                    !selection.availableCoverage -> Text("Katalog nie obejmuje całego obszaru tej trasy. Zmień punkty lub wybierz Overpass.",
                        style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.error)
                    else -> {
                        Text("Brakuje ${selection.missing.size} paczek · %.1f MB".format(selection.downloadBytes/1_000_000.0),
                            style = MaterialTheme.typography.bodyMedium)
                        Button(enabled = !busy,onClick = { requestDownload(selection.missing) }) { Text("Pobierz brakujące dane trasy") }
                    }
                }
            }
        }

        OutlinedButton(onClick = {
            showRegions = !showRegions || catalog == null
            if (showRegions && catalog == null) loadCatalog()
        }, enabled = !busy) {
            Text(when {
                model.isLoadingCatalog.value -> "Pobieranie listy…"
                showRegions && catalog != null -> "Ukryj regiony"
                else -> "Wybierz region do pobrania"
            })
        }
        TextButton(onClick = { loadCatalog(forceCheck = true) }, enabled = !busy) { Text("Sprawdź aktualizacje map") }
        model.catalogError.value?.let { Text(it, color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall) }
        if (showRegions && catalog != null) {
            Text("Regiony mogą współdzielić paczki. Raz pobrane pliki nie są pobierane ponownie.", style = MaterialTheme.typography.bodySmall)
            for (region in catalog.regions) {
                val packs = catalog.packs.filter { it.id in region.packIds }
                val installed = packs.all { it.id in model.installedCatalogPacks.value }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(region.name,style = MaterialTheme.typography.bodyMedium)
                        Text("%.1f MB".format(packs.sumOf { it.sizeBytes } / 1_000_000.0),style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = { requestDownload(packs) },enabled = !busy && !installed) {
                        Text(if (installed) "Pobrano" else "Pobierz")
                    }
                }
            }
            Button(onClick = { requestDownload(catalog.packs) },enabled = !busy && catalog.packs.any { it.id !in model.installedCatalogPacks.value }) {
                Text("Pobierz cały katalog (%.0f MB)".format(catalog.packs.filter { it.id !in model.installedCatalogPacks.value }.sumOf { it.sizeBytes } / 1_000_000.0))
            }
        }
        model.regionDownloadFraction.value?.let { value ->
            LinearProgressIndicator(progress = { value },modifier = Modifier.fillMaxWidth())
        }
        if (model.cancelRegionDownload != null && model.isImportingMap.value) {
            TextButton(onClick = { model.cancelRegionDownload?.invoke() }) { Text("Anuluj pobieranie") }
        }
    }
}
