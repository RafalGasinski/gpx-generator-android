package pl.example.gpxgenerator

import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CompletableDeferred
import pl.example.gpxgenerator.memory.RouteResourceAssessment
import pl.example.gpxgenerator.memory.RouteResourcesException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import pl.example.gpxgenerator.gpx.GpxExporter
import pl.example.gpxgenerator.gpx.SavedRoute
import pl.example.gpxgenerator.routing.WebGpxTarget
import pl.example.gpxgenerator.routing.BrowserGpxTransfer
import pl.example.gpxgenerator.routing.GpxTransferConnection
import pl.example.gpxgenerator.routing.RemoteGpxTransfer
import pl.example.gpxgenerator.routing.UploadedGpx
import pl.example.gpxgenerator.generator.RouteCandidate
import pl.example.gpxgenerator.generator.canFindAlternatives
import pl.example.gpxgenerator.location.AddressSearch
import pl.example.gpxgenerator.location.SearchResultAddress
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.ui.MapSelectionMode
import pl.example.gpxgenerator.offline.packs.RoadPackInfo
import pl.example.gpxgenerator.generator.ViaRoutePlanner

enum class RouteResourceChoice { GENERATE_GPX, STAGES, CANCEL }

internal class PendingRouteChange(val message: String, val candidate: RouteCandidate, val action: () -> Unit)

data class RouteResourceConfirmation(
    val assessment: RouteResourceAssessment,
    val roadbookRequested: Boolean,
    val response: CompletableDeferred<RouteResourceChoice> = CompletableDeferred()
)

enum class GeneratorTab(val label: String) {
    PLANNER("Planer"), MAPS("Mapy"), ROUTE("Trasa"), SAVED("Zapisane"), OPTIONS("Opcje")
}

data class ViaPointInput(val id: Long, val query: String = "", val point: GeoPoint? = null,
    val results: List<SearchResultAddress> = emptyList(), val isSearching: Boolean = false, val revision: Long = 0)

/** Form state and task lifetime survive Activity recreation, including screen rotation. */
class GeneratorViewModel : ViewModel() {
    val taskScope get() = viewModelScope
    val resourceConfirmation = mutableStateOf<RouteResourceConfirmation?>(null)
    val resourceLimit = mutableStateOf<RouteResourcesException?>(null)

    suspend fun confirmResourceUsage(assessment: RouteResourceAssessment,
                                     roadbookRequested: Boolean): RouteResourceChoice = withContext(Dispatchers.Main.immediate) {
        val request = RouteResourceConfirmation(assessment, roadbookRequested)
        resourceConfirmation.value = request
        try { request.response.await() }
        finally { if (resourceConfirmation.value === request) resourceConfirmation.value = null }
    }

    fun useStagedRouting() {
        invalidateRoute()
        selectedTab.value = GeneratorTab.PLANNER
        if (loopMode.value) {
            statusMessage.value = "Zmniejsz długość pętli lub wybierz trasę z punktami via."
            return
        }
        stagedRouting.value = true
        splitLongStages.value = true
        statusMessage.value = "Wybrano automatyczny podział. Możesz dodać obowiązkowe via lub od razu wyznaczyć trasę."
    }

    val selectedTab = mutableStateOf(GeneratorTab.PLANNER)
    val routingErrorDetails = mutableStateOf<Pair<String, String>?>(null)
    val isLocatingStart = mutableStateOf(false)
    val startLocationHint = mutableStateOf<String?>(null)
    val mapFocusRequest = mutableStateOf<GeoPoint?>(null)
    private var locationJob: Job? = null
    val startQuery = mutableStateOf("Kraków")
    val endQuery = mutableStateOf("Żywiec")
    val startPoint = mutableStateOf<GeoPoint?>(GeoPoint(49.9961, 20.0358))
    val endPoint = mutableStateOf<GeoPoint?>(GeoPoint(49.6892, 19.2058))
    val startCoordText = mutableStateOf("49.9961, 20.0358")
    val endCoordText = mutableStateOf("49.6892, 19.2058")
    val showAdvancedCoords = mutableStateOf(false)
    val mapSelectionMode = mutableStateOf(MapSelectionMode.SET_START)
    val loopMode = mutableStateOf(false)
    internal val pendingRouteChange = mutableStateOf<PendingRouteChange?>(null)
    val loopDistance = mutableStateOf("100")
    val loopBearing = mutableStateOf(180.0)
    val allowGravel = mutableStateOf(false)
    val allowSchengenCrossings = mutableStateOf(false)
    val generateRoadbook = mutableStateOf(false)
    val isLoading = mutableStateOf(false)
    val liveProgressText = mutableStateOf("Przygotowywanie...")
    internal val startSearch = AddressSearch()
    internal val endSearch = AddressSearch()
    private val viaSearches = mutableMapOf<Long, AddressSearch>()

    internal fun viaSearch(id: Long): AddressSearch {
        require(viaPoints.value.any { it.id == id })
        return viaSearches.getOrPut(id) { AddressSearch() }
    }

    fun clearViaSearches() {
        viaSearches.values.forEach { it.clear() }
    }
    val currentCandidate = mutableStateOf<RouteCandidate?>(null)
    internal val variants = mutableStateOf<List<RouteCandidate>>(emptyList())
    private var alternativeJob: Job? = null

    internal fun findAlternatives(search: (RouteCandidate, (String) -> Unit) -> List<RouteCandidate>) {
        val original = currentCandidate.value ?: return
        if (!original.canFindAlternatives || variants.value.isNotEmpty() || isLoading.value ||
            isImportingMap.value || isClearingCache.value || isExportingWeb.value || pendingRouteChange.value != null) return
        cancelBrowserTransfer()
        isLoading.value = true
        isError.value = false
        statusMessage.value = null
        liveProgressText.value = "Przygotowuję dane dla alternatyw…"
        alternativeJob = viewModelScope.launch {
            try {
                val choices = runInterruptible(Dispatchers.IO) {
                    search(original) { message -> liveProgressText.value = message }
                }
                if (currentCandidate.value === original) showAlternatives(original, choices)
            } catch (e: Exception) {
                // A cancelled reader may throw InterruptedIOException before runInterruptible
                // can deliver a CancellationException. Treat only a cancelled job as user cancellation.
                if (!isActive || e is CancellationException) {
                    if (currentCandidate.value === original) statusMessage.value = "Anulowano wyszukiwanie alternatyw."
                    if (e is CancellationException) throw e
                    return@launch
                }
                if (currentCandidate.value === original) {
                    isError.value = true
                    statusMessage.value = if (e is RouteResourcesException)
                        "Za duży obszar na alternatywy przy dostępnym limicie pamięci. Zachowano pierwotną trasę."
                    else "Nie udało się znaleźć alternatyw. Zachowano pierwotną trasę. ${e.message.orEmpty()}"
                }
            } finally {
                isLoading.value = false
                alternativeJob = null
            }
        }
    }

    internal fun cancelAlternatives() {
        alternativeJob?.cancel()
    }

    internal fun showAlternatives(original: RouteCandidate, choices: List<RouteCandidate>) {
        if (currentCandidate.value !== original) return
        variants.value = listOf(original) + choices
        statusMessage.value = if (choices.isEmpty()) "Nie znaleziono wystarczająco różnych tras. Zachowano pierwotną trasę." else null
    }

    internal fun selectVariant(index: Int) {
        if (isLoading.value || isExportingWeb.value || pendingRouteChange.value != null) return
        val choice = variants.value.getOrNull(index) ?: return
        if (currentCandidate.value === choice) return
        cancelBrowserTransfer()
        currentCandidate.value = choice
        mapFocusRequest.value = null
        statusMessage.value = null
        isError.value = false
    }

    val isExportingWeb = mutableStateOf(false)
    private var browserTransfer: Job? = null
    internal val uploadedGpx = mutableStateOf<UploadedGpx?>(null)
    private var uploadedGpxConnection: GpxTransferConnection? = null
    var pendingWebExport: pl.example.gpxgenerator.routing.WebExportRequest? = null
    val statusMessage = mutableStateOf<String?>(null)
    val isError = mutableStateOf(false)
    val isClearingCache = mutableStateOf(false)
    val useOfflineRoads = mutableStateOf(false)
    val offlinePacks = mutableStateOf<List<RoadPackInfo>>(emptyList())
    val roadCatalog = mutableStateOf<pl.example.gpxgenerator.offline.packs.RoadPackCatalog?>(null)
    val isLoadingCatalog = mutableStateOf(false)
    val showRoutePackSuggestion = mutableStateOf(false)
    val catalogError = mutableStateOf<String?>(null)
    val installedRoadRelease = mutableStateOf<String?>(null)
    val hasRoadPackUpdates = mutableStateOf(false)
    val roadCatalogChecked = mutableStateOf(false)
    val roadCatalogGeneration = mutableStateOf(0)
    val installedCatalogPacks = mutableStateOf<Set<String>>(emptySet())
    val regionDownloadFraction = mutableStateOf<Float?>(null)
    var cancelRegionDownload: (() -> Unit)? = null
    val isImportingMap = mutableStateOf(false)
    val importProgress = mutableStateOf("")
    val roadSourceInitialized = mutableStateOf(false)
    val stagedRouting = mutableStateOf(false)
    val splitLongStages = mutableStateOf(false)
    val missingStageArea = mutableStateOf<pl.example.gpxgenerator.network.RoadBounds?>(null)
    val automaticStages: Boolean get() = stagedRouting.value && (viaPoints.value.isEmpty() || splitLongStages.value)
    val viaPoints = mutableStateOf<List<ViaPointInput>>(emptyList())
    val selectedViaId = mutableStateOf<Long?>(null)
    private var nextViaId = 1L

    fun cancelBrowserTransfer() {
        val previous = browserTransfer
        browserTransfer = null
        previous?.cancel()
        if (previous != null) isExportingWeb.value = false
    }

    internal fun openWebGpx(target: WebGpxTarget, candidate: RouteCandidate, openEditor: (String) -> Unit) {
        browserTransfer?.cancel()
        browserTransfer = viewModelScope.launch {
            try {
                val bytes = withContext(Dispatchers.Default) {
                    GpxExporter.exportToGpxString(candidate).toByteArray(Charsets.UTF_8)
                }
                isError.value = false
                statusMessage.value = "Oczekiwanie na pobranie GPX przez ${target.label}…"
                val transfer = BrowserGpxTransfer.deliver(target, bytes) { url ->
                    withContext(Dispatchers.Main.immediate) { openEditor(url) }
                }
                if (currentCandidate.value === candidate) {
                    isError.value = !transfer.delivered
                    statusMessage.value = when {
                        transfer.delivered -> "Wysłano GPX do przeglądarki (${transfer.lastRequest})."
                        transfer.lastRequest == null -> "Przez 2 minuty do telefonu nie dotarło żądanie pliku GPX dla ${target.label}."
                        else -> "Odebrano żądanie ${transfer.lastRequest}, ale plik GPX nie został przekazany w ciągu 2 minut."
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                isError.value = true
                statusMessage.value = "Nie udało się przekazać GPX do ${target.label}. Możesz wybrać ręczny import. ${e.message.orEmpty()}"
            }
        }
    }

    internal fun openMapyViaCloud(candidate: RouteCandidate, connection: GpxTransferConnection,
                                  openEditor: (String) -> Unit) {
        if (isExportingWeb.value) return
        cancelBrowserTransfer()
        isExportingWeb.value = true
        browserTransfer = viewModelScope.launch {
            var transferred: UploadedGpx? = null
            var opened = false
            val client = RemoteGpxTransfer()
            try {
                isError.value = false
                statusMessage.value = "Wysyłanie GPX do tymczasowego schowka…"
                val bytes = withContext(Dispatchers.Default) {
                    GpxExporter.exportToGpxString(candidate).toByteArray(Charsets.UTF_8)
                }
                val transfer = client.upload(connection, bytes)
                transferred = transfer
                uploadedGpx.value = transfer
                uploadedGpxConnection = connection
                openEditor(WebGpxTarget.MAPY.importUrl(transfer.url))
                opened = true
                statusMessage.value = "Otwarto Mapy.com. Zaloguj się i zaimportuj GPX. Link jest ważny około 10 minut."
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                isError.value = true
                statusMessage.value = "Nie udało się przekazać GPX do Mapy.com. ${e.message.orEmpty()}"
            } finally {
                if (!opened && transferred != null) {
                    val cleanup = transferred
                    withContext(kotlinx.coroutines.NonCancellable) {
                        kotlinx.coroutines.withTimeoutOrNull(5_000) {
                            runCatching { client.remove(connection, cleanup) }
                        }
                    }
                    if (uploadedGpx.value == cleanup) {
                        uploadedGpx.value = null
                        uploadedGpxConnection = null
                    }
                }
                if (browserTransfer === kotlinx.coroutines.currentCoroutineContext()[Job]) isExportingWeb.value = false
            }
        }
    }

    internal fun removeUploadedGpx() {
        val transfer = uploadedGpx.value ?: return
        val connection = uploadedGpxConnection ?: return
        if (isExportingWeb.value) return
        cancelBrowserTransfer()
        isExportingWeb.value = true
        browserTransfer = viewModelScope.launch {
            try {
                RemoteGpxTransfer().remove(connection, transfer)
                uploadedGpx.value = null
                uploadedGpxConnection = null
                isError.value = false
                statusMessage.value = "Usunięto tymczasowy GPX. Link przestał działać."
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                isError.value = true
                statusMessage.value = "Nie udało się usunąć GPX. Dostęp wygaśnie automatycznie."
            } finally {
                if (browserTransfer === kotlinx.coroutines.currentCoroutineContext()[Job]) isExportingWeb.value = false
            }
        }
    }

    fun locateStart(precise: Boolean, read: suspend () -> GeoPoint?) {
        if (isLoading.value || isLocatingStart.value) return
        startSearch.clear()
        startLocationHint.value = null
        isLocatingStart.value = true
        locationJob = viewModelScope.launch {
            val point = try {
                read()
            } catch (e: CancellationException) {
                throw e
            } catch (_: SecurityException) {
                startLocationHint.value = "Zezwól na lokalizację w ustawieniach aplikacji lub wybierz start na mapie."
                return@launch
            } catch (e: IllegalStateException) {
                startLocationHint.value = e.message
                return@launch
            } finally {
                if (isActive) isLocatingStart.value = false
            }
            if (point == null) {
                startLocationHint.value = "Nie udało się ustalić pozycji. Spróbuj ponownie lub wybierz start na mapie."
                return@launch
            }
            locationJob = null
            invalidateRoute()
            startPoint.value = point
            startCoordText.value = "%.6f, %.6f".format(java.util.Locale.US, point.latitude, point.longitude)
            startQuery.value = if (precise) "Moja lokalizacja" else "Moja lokalizacja (przybliżona)"
            mapSelectionMode.value = MapSelectionMode.SET_START
            mapFocusRequest.value = point
            if (!precise) startLocationHint.value = "Pozycja jest przybliżona. Sprawdź pinezkę na mapie."
        }
    }

    fun cancelStartLocation() {
        locationJob?.cancel()
        locationJob = null
        isLocatingStart.value = false
    }

    fun addVia(): Long? {
        if (viaPoints.value.size >= ViaRoutePlanner.MAX_VIA_POINTS) return null
        val id = nextViaId++
        viaPoints.value = viaPoints.value + ViaPointInput(id)
        selectVia(id)
        invalidateRoute()
        return id
    }

    fun selectRoutePoint(mode: MapSelectionMode) {
        mapSelectionMode.value = mode
        mapFocusRequest.value = when (mode) {
            MapSelectionMode.SET_START -> startPoint.value
            MapSelectionMode.SET_END -> endPoint.value
            else -> null
        }
    }

    fun selectVia(id: Long) {
        if (viaPoints.value.none { it.id == id }) return
        selectedViaId.value = id
        mapSelectionMode.value = MapSelectionMode.SET_VIA
        mapFocusRequest.value = viaPoints.value.first { it.id == id }.point
    }

    fun removeVia(id: Long) {
        viaSearches.remove(id)?.clear()
        viaPoints.value = viaPoints.value.filterNot { it.id == id }
        if (selectedViaId.value == id) {
            selectedViaId.value = null
            if (mapSelectionMode.value == MapSelectionMode.SET_VIA) mapSelectionMode.value = MapSelectionMode.SET_END
        }
        invalidateRoute()
    }

    fun moveVia(id: Long, delta: Int) {
        val items = viaPoints.value.toMutableList()
        val index = items.indexOfFirst { it.id == id }
        val target = index + delta
        if (index < 0 || target !in items.indices) return
        val item = items.removeAt(index)
        items.add(target, item)
        viaPoints.value = items
        invalidateRoute()
    }

    fun editViaQuery(id: Long, query: String) {
        viaSearches[id]?.clear()
        updateVia(id) { it.copy(query = query, point = null, results = emptyList(), isSearching = false, revision = it.revision + 1) }
        invalidateRoute()
    }

    fun setViaPoint(id: Long, point: GeoPoint, label: String = "Punkt z mapy") {
        viaSearches[id]?.clear()
        updateVia(id) { it.copy(point = point, query = label, results = emptyList(), isSearching = false, revision = it.revision + 1) }
        invalidateRoute()
    }

    fun beginViaSearch(id: Long): ViaPointInput? {
        val item = viaPoints.value.firstOrNull { it.id == id } ?: return null
        updateVia(id) { it.copy(isSearching = true, results = emptyList()) }
        return item
    }

    fun finishViaSearch(id: Long, revision: Long, results: List<SearchResultAddress>): Boolean {
        if (viaPoints.value.none { it.id == id && it.revision == revision }) return false
        updateVia(id) { it.copy(isSearching = false, results = results) }
        return true
    }

    fun clearViaPoints() {
        clearViaSearches()
        viaSearches.clear()
        viaPoints.value = emptyList()
        selectedViaId.value = null
        if (mapSelectionMode.value == MapSelectionMode.SET_VIA) mapSelectionMode.value = MapSelectionMode.SET_START
        invalidateRoute()
    }

    private fun updateVia(id: Long, change: (ViaPointInput) -> ViaPointInput) {
        viaPoints.value = viaPoints.value.map { if (it.id == id) change(it) else it }
    }

    /** The GPX and optional roadbook are already decoded before we ask to discard anything. */
    internal fun requestSavedRoute(route: SavedRoute, restored: RouteCandidate) {
        if (isLoading.value || isImportingMap.value || isLocatingStart.value) return
        require(restored.savedGpx?.id == route.id)
        if (currentCandidate.value?.savedGpx?.id == route.id) {
            selectedTab.value = GeneratorTab.ROUTE
            return
        }
        requestRouteChange("Wczytanie trasy „${route.name}”") {
            startSearch.clear()
            endSearch.clear()
            clearViaSearches()
            viaSearches.clear()
            selectedViaId.value = null
            mapSelectionMode.value = MapSelectionMode.SET_START
            fun coords(point: GeoPoint) = "%.6f, %.6f".format(java.util.Locale.US, point.latitude, point.longitude)
            startPoint.value = restored.start
            endPoint.value = restored.end
            startCoordText.value = coords(restored.start)
            endCoordText.value = coords(restored.end)
            startQuery.value = startCoordText.value
            endQuery.value = endCoordText.value
            loopMode.value = restored.loopTargetKm != null
            restored.loopTargetKm?.let { loopDistance.value = it.toString().removeSuffix(".0") }
            route.loopBearing?.let { loopBearing.value = it }
            viaPoints.value = if (loopMode.value) emptyList() else restored.viaPoints.map {
                ViaPointInput(nextViaId++, coords(it), it)
            }
            stagedRouting.value = route.staged
            splitLongStages.value = route.automaticStages
            route.preferences?.let {
                allowGravel.value = it.allowGravel
                allowSchengenCrossings.value = it.allowSchengenCrossings
            }
            generateRoadbook.value = restored.roadbook != null
            currentCandidate.value = restored
            selectedTab.value = GeneratorTab.ROUTE
        }
    }

    fun requestLoopMode(value: Boolean) {
        if (isLoading.value || value == loopMode.value) return
        requestRouteChange(if (value) "Przełączenie na pętlę" else "Przełączenie na trasę start–meta") {
            applyLoopMode(value)
        }
    }

    fun requestRouteChange(action: () -> Unit) = requestRouteChange("Edycja trasy lub jej ustawień", action)

    fun requestRouteChange(message: String, action: () -> Unit) {
        if (isLoading.value) return
        val candidate = currentCandidate.value
        if (candidate == null) {
            invalidateRoute()
            action()
        } else if (pendingRouteChange.value == null) {
            pendingRouteChange.value = PendingRouteChange(message, candidate, action)
        }
    }

    fun confirmRouteChange() {
        val request = pendingRouteChange.value ?: return
        pendingRouteChange.value = null
        if (isLoading.value || currentCandidate.value !== request.candidate) return
        invalidateRoute()
        request.action()
    }

    fun cancelRouteChange() {
        pendingRouteChange.value = null
    }

    private fun applyLoopMode(value: Boolean) {
        startSearch.clear()
        endSearch.clear()
        clearViaSearches()
        invalidateRoute()
        loopMode.value = value
        mapSelectionMode.value = MapSelectionMode.SET_START
    }

    fun invalidateRoute() {
        missingStageArea.value = null
        cancelAlternatives()
        variants.value = emptyList()
        pendingRouteChange.value = null
        resourceConfirmation.value?.response?.complete(RouteResourceChoice.CANCEL)
        resourceLimit.value = null
        cancelStartLocation()
        startLocationHint.value = null
        mapFocusRequest.value = null
        cancelBrowserTransfer()
        routingErrorDetails.value = null
        currentCandidate.value = null
        statusMessage.value = null
        isError.value = false
    }
}
