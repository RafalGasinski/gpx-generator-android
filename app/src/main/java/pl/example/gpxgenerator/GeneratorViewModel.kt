package pl.example.gpxgenerator

import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.example.gpxgenerator.gpx.GpxExporter
import pl.example.gpxgenerator.routing.GpxStudioTransfer
import pl.example.gpxgenerator.generator.RouteCandidate
import pl.example.gpxgenerator.location.SearchResultAddress
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.ui.MapSelectionMode
import pl.example.gpxgenerator.offline.packs.RoadPackInfo
import pl.example.gpxgenerator.generator.ViaRoutePlanner

data class ViaPointInput(val id: Long, val query: String = "", val point: GeoPoint? = null,
    val results: List<SearchResultAddress> = emptyList(), val isSearching: Boolean = false, val revision: Long = 0)

/** Form state and task lifetime survive Activity recreation, including screen rotation. */
class GeneratorViewModel : ViewModel() {
    val taskScope get() = viewModelScope
    val startQuery = mutableStateOf("Kraków")
    val endQuery = mutableStateOf("Żywiec")
    val startPoint = mutableStateOf<GeoPoint?>(GeoPoint(49.9961, 20.0358))
    val endPoint = mutableStateOf<GeoPoint?>(GeoPoint(49.6892, 19.2058))
    val startCoordText = mutableStateOf("49.9961, 20.0358")
    val endCoordText = mutableStateOf("49.6892, 19.2058")
    val showAdvancedCoords = mutableStateOf(false)
    val mapSelectionMode = mutableStateOf(MapSelectionMode.SET_START)
    val loopMode = mutableStateOf(false)
    val loopDistance = mutableStateOf("100")
    val loopBearing = mutableStateOf(180.0)
    val allowGravel = mutableStateOf(false)
    val allowSchengenCrossings = mutableStateOf(false)
    val generateRoadbook = mutableStateOf(false)
    val isLoading = mutableStateOf(false)
    val liveProgressText = mutableStateOf("Przygotowywanie...")
    val isSearchingStart = mutableStateOf(false)
    val isSearchingEnd = mutableStateOf(false)
    val startSearchResults = mutableStateOf<List<SearchResultAddress>>(emptyList())
    val endSearchResults = mutableStateOf<List<SearchResultAddress>>(emptyList())
    val currentCandidate = mutableStateOf<RouteCandidate?>(null)
    val isExportingWeb = mutableStateOf(false)
    private var studioTransfer: Job? = null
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
    val installedCatalogPacks = mutableStateOf<Set<String>>(emptySet())
    val regionDownloadFraction = mutableStateOf<Float?>(null)
    var cancelRegionDownload: (() -> Unit)? = null
    val isImportingMap = mutableStateOf(false)
    val importProgress = mutableStateOf("")
    val roadSourceInitialized = mutableStateOf(false)
    val viaPoints = mutableStateOf<List<ViaPointInput>>(emptyList())
    val selectedViaId = mutableStateOf<Long?>(null)
    private var nextViaId = 1L

    fun cancelStudioTransfer() {
        studioTransfer?.cancel()
    }

    fun openGpxStudio(candidate: RouteCandidate, openEditor: (String) -> Unit) {
        studioTransfer?.cancel()
        studioTransfer = viewModelScope.launch {
            try {
                val bytes = withContext(Dispatchers.Default) {
                    GpxExporter.exportToGpxString(candidate).toByteArray(Charsets.UTF_8)
                }
                isError.value = false
                statusMessage.value = "Oczekiwanie na pobranie GPX przez gpx.studio…"
                val delivered = GpxStudioTransfer.deliver(bytes) { url ->
                    withContext(Dispatchers.Main.immediate) { openEditor(url) }
                }
                if (currentCandidate.value === candidate) {
                    isError.value = !delivered
                    statusMessage.value = if (delivered) "Przekazano plik GPX do przeglądarki."
                        else "Edytor nie odebrał pliku. Ponów otwarcie lub wybierz ręczny import."
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                isError.value = true
                statusMessage.value = "Nie udało się przekazać GPX do gpx.studio. Możesz wybrać ręczny import. ${e.message.orEmpty()}"
            }
        }
    }

    fun addVia(): Long? {
        if (viaPoints.value.size >= ViaRoutePlanner.MAX_VIA_POINTS) return null
        val id = nextViaId++
        viaPoints.value = viaPoints.value + ViaPointInput(id)
        selectVia(id)
        invalidateRoute()
        return id
    }

    fun selectVia(id: Long) {
        if (viaPoints.value.none { it.id == id }) return
        selectedViaId.value = id
        mapSelectionMode.value = MapSelectionMode.SET_VIA
    }

    fun removeVia(id: Long) {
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
        updateVia(id) { it.copy(query = query, point = null, results = emptyList(), isSearching = false, revision = it.revision + 1) }
        invalidateRoute()
    }

    fun setViaPoint(id: Long, point: GeoPoint, label: String = "Punkt z mapy") {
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
        viaPoints.value = emptyList()
        selectedViaId.value = null
        if (mapSelectionMode.value == MapSelectionMode.SET_VIA) mapSelectionMode.value = MapSelectionMode.SET_START
        invalidateRoute()
    }

    private fun updateVia(id: Long, change: (ViaPointInput) -> ViaPointInput) {
        viaPoints.value = viaPoints.value.map { if (it.id == id) change(it) else it }
    }

    private fun invalidateRoute() {
        currentCandidate.value = null
        statusMessage.value = null
        isError.value = false
    }
}
