package pl.example.gpxgenerator

import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import pl.example.gpxgenerator.generator.RouteCandidate
import pl.example.gpxgenerator.location.SearchResultAddress
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.ui.MapSelectionMode
import pl.example.gpxgenerator.offline.packs.RoadPackInfo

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
    val allowGravel = mutableStateOf(false)
    val isLoading = mutableStateOf(false)
    val liveProgressText = mutableStateOf("Przygotowywanie...")
    val isSearchingStart = mutableStateOf(false)
    val isSearchingEnd = mutableStateOf(false)
    val startSearchResults = mutableStateOf<List<SearchResultAddress>>(emptyList())
    val endSearchResults = mutableStateOf<List<SearchResultAddress>>(emptyList())
    val currentCandidate = mutableStateOf<RouteCandidate?>(null)
    val statusMessage = mutableStateOf<String?>(null)
    val isError = mutableStateOf(false)
    val isClearingCache = mutableStateOf(false)
    val useOfflineRoads = mutableStateOf(false)
    val offlinePacks = mutableStateOf<List<RoadPackInfo>>(emptyList())
    val isImportingMap = mutableStateOf(false)
    val importProgress = mutableStateOf("")
    val roadSourceInitialized = mutableStateOf(false)
}
