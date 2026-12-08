package pl.example.gpxgenerator.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import pl.example.gpxgenerator.generator.LoopRoutePlanner
import pl.example.gpxgenerator.network.RoadBounds
import pl.example.gpxgenerator.GeneratorViewModel
import pl.example.gpxgenerator.borders.CountryBoundaryAssets
import pl.example.gpxgenerator.offline.packs.*
import java.io.File

@Composable
fun RegionDownloads(model: GeneratorViewModel, store: RoadPackStore,
                    onSourceChanged: () -> Unit, onInstalled: () -> Unit) {
    val app = LocalContext.current.applicationContext
    val directory = remember(app) { File(app.filesDir,"road_packs") }
    val client = remember(app) { RoadPackDownloadClient(File(app.cacheDir,"road_pack_downloads")) }
    val busy = model.isLoading.value || model.isImportingMap.value || model.isClearingCache.value || model.isLoadingCatalog.value
    val scope = model.taskScope

    LaunchedEffect(model.offlinePacks.value, model.roadCatalog.value, model.isImportingMap.value) {
        val catalog = model.roadCatalog.value
        if (catalog != null && !model.isImportingMap.value) {
            val job = currentCoroutineContext()
            model.installedCatalogPacks.value = withContext(Dispatchers.IO) {
                catalog.packs.filter { client.installed(it,directory) { job.ensureActive() } }.map { it.id }.toSet()
            }
        }
    }

    fun loadCatalog() {
        scope.launch {
            model.isLoadingCatalog.value = true
            model.catalogError.value = null
            try {
                val job = currentCoroutineContext()
                val catalog = withContext(Dispatchers.IO) { client.catalog { job.ensureActive() } }
                model.installedCatalogPacks.value = emptySet()
                model.roadCatalog.value = catalog
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                model.catalogError.value = e.message ?: "Nie udało się pobrać regionów"
            } finally { model.isLoadingCatalog.value = false }
        }
    }

    fun download(packs: List<RemoteRoadPack>) {
        val missing = packs.distinctBy { it.id }.filter { it.id !in model.installedCatalogPacks.value }
        if (missing.isEmpty()) return
        val task = scope.launch {
            model.isImportingMap.value = true
            model.importProgress.value = "Rozpoczynanie pobierania..."
            onSourceChanged()
            try {
                val job = currentCoroutineContext()
                for ((index,pack) in missing.withIndex()) {
                    var lastPercent = -1
                    withContext(Dispatchers.IO) {
                        if (client.installed(pack,directory) { job.ensureActive() }) return@withContext
                        val file = client.download(pack, checkpoint = { job.ensureActive() }) { bytes ->
                            job.ensureActive()
                            val percent = (bytes * 100 / pack.sizeBytes).toInt()
                            if (percent != lastPercent) {
                                lastPercent = percent
                                model.regionDownloadFraction.value = bytes.toFloat()/pack.sizeBytes
                                model.importProgress.value = "${index+1}/${missing.size}: ${pack.name} — $percent%"
                            }
                        }
                        job.ensureActive()
                        model.regionDownloadFraction.value = null
                        model.importProgress.value = "Sprawdzanie i instalacja: ${pack.name}"
                        client.install(pack,file,store) { job.ensureActive() }
                    }
                    model.installedCatalogPacks.value = model.installedCatalogPacks.value + pack.id
                    model.offlinePacks.value = withContext(Dispatchers.IO) { store.packs() }
                }
                onInstalled()
                model.isError.value = false
                model.statusMessage.value = "Regiony gotowe do trasowania offline."
            } catch (e: Exception) {
                if (e is CancellationException || !currentCoroutineContext().isActive) {
                    model.isError.value = false
                    model.statusMessage.value = "Pobieranie przerwane. Przy kolejnej próbie wznowimy zachowany fragment."
                } else {
                    model.isError.value = true
                    model.statusMessage.value = "Nie udało się pobrać regionu: ${e.message}"
                }
            } finally {
                model.offlinePacks.value = withContext(NonCancellable + Dispatchers.IO) { store.packs() }
                model.isImportingMap.value = false
                model.regionDownloadFraction.value = null
                model.cancelRegionDownload = null
            }
        }
        model.cancelRegionDownload = { task.cancel(); client.cancel() }
    }

    val routeBounds = runCatching {
        val start = requireNotNull(model.startPoint.value) { "Wybierz punkt startowy na mapie lub z wyników wyszukiwania." }
        if (model.loopMode.value) {
            val distance = model.loopDistance.value.trim().replace(',', '.').toDoubleOrNull()
                ?: throw IllegalArgumentException("Wpisz długość pętli.")
            LoopRoutePlanner.plan(start,distance,model.loopBearing.value).bounds
        } else {
            val end = requireNotNull(model.endPoint.value) { "Wybierz punkt końcowy na mapie lub z wyników wyszukiwania." }
            val via = model.viaPoints.value.mapIndexed { i,point -> requireNotNull(point.point) { "Ustaw Via ${i+1}." } }
            RoadBounds.around(listOf(start)+via+end)
        }
    }

    val bounds = routeBounds.getOrNull()
    val start = model.startPoint.value
    val schengen = model.allowSchengenCrossings.value
    val catalog = model.roadCatalog.value
    val installed = model.offlinePacks.value
    val installedIds = model.installedCatalogPacks.value
    val show = model.showRoutePackSuggestion.value
    var requestCatalog by remember { mutableStateOf(false) }
    var suggestion by remember(show, start, bounds, schengen, catalog, installed, installedIds) {
        mutableStateOf<Result<RoutePackSelection>?>(null)
    }
    LaunchedEffect(show, start, bounds, schengen, catalog, installed, installedIds) {
        if (show && start != null && bounds != null) {
            suggestion = withContext(Dispatchers.IO) {
                runCatching {
                    val areas = installed.flatMap { it.coveredBounds }
                    val policy = if (RoadPackReader.covers(bounds, areas)) null
                        else CountryBoundaryAssets.policy(app, start, schengen)
                    RoadPackSelector.select(bounds, catalog, installedIds, areas, policy)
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
                    selection.installedCoverage -> Text("Masz dane dla całego obszaru tej trasy.",style = MaterialTheme.typography.bodySmall)
                    catalog == null -> Unit
                    !selection.availableCoverage -> Text("Katalog nie obejmuje całego obszaru tej trasy. Zmień punkty lub wybierz Overpass.",
                        style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.error)
                    else -> {
                        Text("Brakuje ${selection.missing.size} paczek · %.1f MB".format(selection.downloadBytes/1_000_000.0),
                            style = MaterialTheme.typography.bodyMedium)
                        Button(enabled = !busy,onClick = { download(selection.missing) }) { Text("Pobierz brakujące dane trasy") }
                    }
                }
            }
        }

        OutlinedButton(onClick = { loadCatalog() }, enabled = !busy) {
            Text(if (model.isLoadingCatalog.value) "Pobieranie listy..." else
                if (model.roadCatalog.value == null) "Wybierz region do pobrania" else "Odśwież listę regionów")
        }
        model.catalogError.value?.let { Text(it, color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall) }
        model.roadCatalog.value?.let { catalog ->
            Text("Regiony do pobrania", style = MaterialTheme.typography.titleSmall)
            Text("Regiony mogą współdzielić paczki. Raz pobrane pliki nie są pobierane ponownie.", style = MaterialTheme.typography.bodySmall)
            for (region in catalog.regions) {
                val packs = catalog.packs.filter { it.id in region.packIds }
                val installed = packs.all { it.id in model.installedCatalogPacks.value }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(region.name,style = MaterialTheme.typography.bodyMedium)
                        Text("%.1f MB".format(packs.sumOf { it.sizeBytes } / 1_000_000.0),style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = { download(packs) },enabled = !busy && !installed) {
                        Text(if (installed) "Pobrano" else "Pobierz")
                    }
                }
            }
            Button(onClick = { download(catalog.packs) },enabled = !busy && catalog.packs.any { it.id !in model.installedCatalogPacks.value }) {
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
