package pl.example.gpxgenerator

import android.content.Context
import java.io.File
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import pl.example.gpxgenerator.ui.ObserveInstalledRegions
import pl.example.gpxgenerator.ui.RouteResult
import pl.example.gpxgenerator.ui.SavedRoutesTab
import pl.example.gpxgenerator.offline.packs.RoadPackStore
import pl.example.gpxgenerator.routing.NavAppInfo
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import pl.example.gpxgenerator.ui.AppTheme
import pl.example.gpxgenerator.ui.ThemeMode
import pl.example.gpxgenerator.ui.ThemeSelector
import androidx.lifecycle.ViewModelProvider
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.example.gpxgenerator.generator.LoopRoutePlanner
import pl.example.gpxgenerator.ui.CurrentLocationButton
import pl.example.gpxgenerator.ui.LoopRouteEditor
import pl.example.gpxgenerator.generator.RouteCandidateGenerator
import pl.example.gpxgenerator.location.GeocoderHelper
import pl.example.gpxgenerator.ui.AddressSearchField
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.model.RoutePreferences
import pl.example.gpxgenerator.routing.NavAppDetector
import pl.example.gpxgenerator.routing.OsmAndHelper
import pl.example.gpxgenerator.routing.OsmAndStatus
import pl.example.gpxgenerator.ui.MapSelectionMode
import pl.example.gpxgenerator.ui.RoutePointSelector
import pl.example.gpxgenerator.ui.ViaPointsEditor
import pl.example.gpxgenerator.ui.ViaMapPoint
import pl.example.gpxgenerator.ui.OsmMapView
import pl.example.gpxgenerator.ui.OfflineRoadSource
import java.util.Locale

class MainActivity : ComponentActivity() {

    private val generatorViewModel by lazy { ViewModelProvider(this)[GeneratorViewModel::class.java] }

    private val savedRoutes by lazy { ViewModelProvider(this)[SavedRoutesViewModel::class.java] }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        OsmAndHelper.bindAidlService(this)

        setContent {
            AppTheme(applicationContext, onDarkThemeChanged = { dark ->
                val barColor = if (dark) android.graphics.Color.rgb(20, 18, 24) else android.graphics.Color.rgb(255, 251, 254)
                val style = if (dark) SystemBarStyle.dark(barColor) else SystemBarStyle.light(barColor, barColor)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }) { themeMode, onThemeModeChanged ->
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    GeneratorScreen(generatorViewModel, savedRoutes, themeMode, onThemeModeChanged)
                }
            }
        }
    }

    override fun onStop() {
        if (!isChangingConfigurations) generatorViewModel.cancelStartLocation()
        super.onStop()
    }

    override fun onDestroy() {
        super.onDestroy()
        OsmAndHelper.unbindAidlService(this)
    }
}

private data class RoutePreset(val title: String, val start: String, val end: String)

private val PRESETS = listOf(
    RoutePreset("Beskidy (Kraków -> Żywiec)", "49.9961, 20.0358", "49.6892, 19.2058"),
    RoutePreset("Podhale (Nowy Sącz -> Zakopane)", "49.6218, 20.6970", "49.2992, 19.9496"),
    RoutePreset("Bieszczady (Sanok -> Ustrzyki Górne)", "49.5609, 22.2063", "49.1064, 22.6481")
)

@Composable
private fun GeneratorScreen(model: GeneratorViewModel, saved: SavedRoutesViewModel,
                            themeMode: ThemeMode, onThemeModeChanged: (ThemeMode) -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { RoadPackStore(File(context.filesDir, "road_packs")) }
    LaunchedEffect(model) {
        if (!model.roadSourceInitialized.value) {
            val (packs, release) = withContext(Dispatchers.IO) { store.packs() to store.release() }
            model.offlinePacks.value = packs
            model.installedRoadRelease.value = release
            model.useOfflineRoads.value = context.getSharedPreferences("road_source", Context.MODE_PRIVATE)
                .getBoolean("offline_packs", false)
            model.roadSourceInitialized.value = true
        }
    }
    val osmandStatus = remember { mutableStateOf(OsmAndHelper.checkOsmAndStatus(context)) }
    val installedNavApps = remember { mutableStateOf(NavAppDetector.getInstalledNavApps(context)) }
    LaunchedEffect(Unit) {
        osmandStatus.value = OsmAndHelper.checkOsmAndStatus(context)
    }
    ObserveInstalledRegions(model)
    pl.example.gpxgenerator.ui.RouteResourceDialogs(model)
    pl.example.gpxgenerator.ui.RouteChangeDialog(model)
    val selected by model.selectedTab
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(selected) {
        focusManager.clearFocus(force = true)
        keyboard?.hide()
    }
    val pages = rememberSaveableStateHolder()
    LaunchedEffect(model.isLoading.value) {
        if (model.isLoading.value) pages.removeState(GeneratorTab.ROUTE.name)
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TabRow(selectedTabIndex = selected.ordinal) {
            GeneratorTab.entries.forEach { tab ->
                Tab(selected = selected == tab, onClick = { model.selectedTab.value = tab }) {
                    Text(tab.label, modifier = Modifier.padding(vertical = 16.dp),
                        style = MaterialTheme.typography.labelMedium,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
        pages.SaveableStateProvider(selected.name) {
            val page = if (selected == GeneratorTab.SAVED) Modifier.fillMaxSize() else {
                val routeId = if (selected == GeneratorTab.ROUTE) model.currentCandidate.value?.savedGpx?.id else null
                val scroll = key(routeId) { rememberScrollState() }
                Modifier.fillMaxSize().verticalScroll(scroll).padding(16.dp)
            }
            Column(page,
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (selected != GeneratorTab.PLANNER && selected != GeneratorTab.SAVED) StatusMessage(model)
                when (selected) {
                    GeneratorTab.PLANNER -> {
                        RoutePlannerTab(model)
                        StatusMessage(model)
                    }
                    GeneratorTab.MAPS -> OfflineRoadSource(model, store, onSourceChanged = model::invalidateRoute)
                    GeneratorTab.ROUTE -> {
                        val candidate = model.currentCandidate.value
                        if (candidate != null) RouteResult(candidate, model, installedNavApps.value, saved)
                        else {
                            if (model.isLoading.value) RouteProgress(model.liveProgressText.value)
                            else {
                                Text("Wyznacz trasę w zakładce „${GeneratorTab.PLANNER.label}” lub wczytaj ją z zapisanych.")
                                Button(onClick = { model.selectedTab.value = GeneratorTab.SAVED }) {
                                    Text("Wczytaj z zapisanych")
                                }
                            }
                            OutlinedButton(onClick = { model.selectedTab.value = GeneratorTab.PLANNER }) { Text("Wróć do planera") }
                        }
                    }
                    GeneratorTab.SAVED -> SavedRoutesTab(saved, model)
                    GeneratorTab.OPTIONS -> AppOptions(model, themeMode, onThemeModeChanged, osmandStatus, installedNavApps)
                }
            }
        }
    }
}

@Composable
private fun RouteProgress(details: String) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                Text("Wyznaczanie trasy", style = MaterialTheme.typography.titleSmall)
            }
            TextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) "Ukryj szczegóły" else "Pokaż szczegóły")
            }
            if (expanded) Text(details, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun StatusMessage(model: GeneratorViewModel) {
    val statusMessage by model.statusMessage
    val isError by model.isError
    statusMessage?.let { msg ->
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer
            )
        ) {
            SelectionContainer {
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(12.dp)
                )
            }
            model.routingErrorDetails.value?.takeIf { isError && it.first == msg }?.let { (_, details) ->
                var open by rememberSaveable(details) { mutableStateOf(false) }
                TextButton(onClick = { open = !open }) {
                    Text(if (open) "Ukryj szczegóły błędu" else "Szczegóły błędu")
                }
                if (open) SelectionContainer { Text(details, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

@Composable
private fun AppOptions(model: GeneratorViewModel, themeMode: ThemeMode, onThemeModeChanged: (ThemeMode) -> Unit,
                       osmandStatus: MutableState<OsmAndStatus>, installedNavApps: MutableState<List<NavAppInfo>>) {
    val context = LocalContext.current
    val applicationContext = context.applicationContext
    val scope = model.taskScope
    val isLoading by model.isLoading
    var isClearingCache by model.isClearingCache
    var isError by model.isError
    var statusMessage by model.statusMessage
    ThemeSelector(themeMode, onThemeModeChanged)

    // Status OsmAnd
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = when (osmandStatus.value) {
                is OsmAndStatus.Installed -> MaterialTheme.colorScheme.secondaryContainer
                OsmAndStatus.NotInstalled -> MaterialTheme.colorScheme.errorContainer
            }
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Status OsmAnd",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                )
                when (val s = osmandStatus.value) {
                    is OsmAndStatus.Installed -> {
                        Text(
                            text = "Zainstalowano: ${s.packageName} ${if (s.isAidlConnected) "(AIDL Połączono)" else "(Gotowy Intent)"}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    OsmAndStatus.NotInstalled -> {
                        Text(
                            text = "OsmAnd nie jest zainstalowany. Możesz zapisać GPX lub otworzyć go w innej aplikacji.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }
            TextButton(onClick = {
                OsmAndHelper.bindAidlService(context)
                osmandStatus.value = OsmAndHelper.checkOsmAndStatus(context)
                installedNavApps.value = NavAppDetector.getInstalledNavApps(context)
            }) {
                Text("Odśwież")
            }
        }
    }

    OutlinedButton(
        onClick = {
            scope.launch {
                isClearingCache = true
                try {
                    val result = withContext(Dispatchers.IO) {
                        pl.example.gpxgenerator.network.OverpassCacheManager.clearAllCache(applicationContext)
                    }
                    isError = result.isFailure
                    statusMessage = result.fold(
                        onSuccess = { "Wyczyszczono cache dróg. Punkty i wyznaczona trasa zostały zachowane." },
                        onFailure = { "Nie udało się wyczyścić cache: ${it.message}" }
                    )
                } finally {
                    isClearingCache = false
                }
            }
        },
        enabled = !isLoading && !isClearingCache,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(if (isClearingCache) "Czyszczenie cache..." else "Wyczyść cache dróg")
    }

}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoutePlannerTab(model: GeneratorViewModel) {
    val context = LocalContext.current
    val applicationContext = context.applicationContext
    val scope = model.taskScope

    var startQuery by model.startQuery
    var endQuery by model.endQuery

    var startPoint by model.startPoint
    var endPoint by model.endPoint

    var startCoordText by model.startCoordText
    var endCoordText by model.endCoordText

    var showAdvancedCoords by model.showAdvancedCoords

    var mapSelectionMode by model.mapSelectionMode
    var allowGravel by model.allowGravel

    var isLoading by model.isLoading
    var liveProgressText by model.liveProgressText

    var currentCandidate by model.currentCandidate
    var statusMessage by model.statusMessage
    var isError by model.isError
    val isClearingCache by model.isClearingCache

    LoopRouteEditor(model)

    // Sekcja Wyszukiwarki Adresów i Miejsc
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Start i meta",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )

            AddressSearchField("Start · adres lub miejsce", startQuery, !isLoading && !model.isLocatingStart.value,
                model.startSearch, scope, requestChange = model::requestRouteChange,
                onEdit = { text ->
                    model.invalidateRoute()
                    startQuery = text
                    startPoint = null
                    startCoordText = ""
                },
                onSelect = { result ->
                    model.invalidateRoute()
                    startQuery = result.displayName
                    startPoint = result.point
                    startCoordText = "%.6f, %.6f".format(Locale.US, result.point.latitude, result.point.longitude)
                    model.mapFocusRequest.value = result.point
                })
            CurrentLocationButton(model)

            if (!model.loopMode.value) {
                AddressSearchField("Meta · adres lub miejsce", endQuery, !isLoading, model.endSearch, scope, requestChange = model::requestRouteChange,
                    onEdit = { text ->
                        model.invalidateRoute()
                        endQuery = text
                        endPoint = null
                        endCoordText = ""
                    },
                    onSelect = { result ->
                        model.invalidateRoute()
                        endQuery = result.displayName
                        endPoint = result.point
                        endCoordText = "%.6f, %.6f".format(Locale.US, result.point.latitude, result.point.longitude)
                        model.mapFocusRequest.value = result.point
                    })
            }
        }
    }

    // Sekcja Interaktywnej Mapy OSM
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clipToBounds()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Mapa i punkty trasy", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
            if (!model.loopMode.value) RoutePointSelector(model)
            else Text("Dotknij mapy, aby ustawić Start i koniec pętli.")

            OsmMapView(
                startPoint = startPoint,
                focusRequest = model.mapFocusRequest.value,
                onFocusHandled = { model.mapFocusRequest.value = null },
                endPoint = if (model.loopMode.value) null else endPoint,
                routePoints = currentCandidate?.roadPoints,
                selectionMode = if (isLoading) MapSelectionMode.VIEW_ONLY else if (model.loopMode.value) MapSelectionMode.SET_START else mapSelectionMode,
                viaPoints = if (model.loopMode.value) currentCandidate?.viaPoints?.mapIndexed { index, point -> ViaMapPoint(-index.toLong() - 1, index + 1, point) }.orEmpty() else model.viaPoints.value.mapIndexedNotNull { index, via -> via.point?.let { ViaMapPoint(via.id, index + 1, it) } },
                selectedViaId = model.selectedViaId.value,
                onViaPointSet = { id, point -> model.requestRouteChange { model.setViaPoint(id, point) } },
                onMarkerSelected = { mode, id ->
                    if (mode == MapSelectionMode.SET_VIA && id != null) model.selectVia(id)
                    else model.selectRoutePoint(mode)
                },
                onPointSelected = { clickedPt ->
                    model.requestRouteChange {
                        model.invalidateRoute()
                        if (model.loopMode.value || mapSelectionMode == MapSelectionMode.SET_START) {
                            model.startSearch.clear()
                            startPoint = clickedPt
                            startCoordText = String.format(Locale.US, "%.4f, %.4f", clickedPt.latitude, clickedPt.longitude)
                            startQuery = "Punkt z mapy"
                        } else if (mapSelectionMode == MapSelectionMode.SET_END) {
                            model.endSearch.clear()
                            endPoint = clickedPt
                            endCoordText = String.format(Locale.US, "%.4f, %.4f", clickedPt.latitude, clickedPt.longitude)
                            endQuery = "Punkt z mapy"
                        } else if (mapSelectionMode == MapSelectionMode.SET_VIA) {
                            model.selectedViaId.value?.let { model.setViaPoint(it, clickedPt) }
                        }
                    }
                },
                onStartPointSet = { draggedPt ->
                    model.requestRouteChange {
                        model.invalidateRoute()
                        model.startSearch.clear()
                        startPoint = draggedPt
                        startCoordText = String.format(Locale.US, "%.4f, %.4f", draggedPt.latitude, draggedPt.longitude)
                        startQuery = "Przesunięty Start"
                    }
                },
                onEndPointSet = { draggedPt ->
                    model.requestRouteChange {
                        model.invalidateRoute()
                        model.endSearch.clear()
                        endPoint = draggedPt
                        endCoordText = String.format(Locale.US, "%.4f, %.4f", draggedPt.latitude, draggedPt.longitude)
                        endQuery = "Przesunięta Meta"
                    }
                }
            )

            Text(if (model.loopMode.value) "S — Start i powrót · 1–2 — punkty pomocnicze" else "S — Start · 1–5 — punkty via · M — Meta", style = MaterialTheme.typography.bodySmall)
            if (!model.loopMode.value) ViaPointsEditor(model)
        }
    }

    // Sekcja Zaawansowana: Ręczne Współrzędne
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showAdvancedCoords = !showAdvancedCoords },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Wpisz współrzędne",
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                )
                Text(if (showAdvancedCoords) "▲ Zwiń" else "▼ Rozwiń", style = MaterialTheme.typography.labelMedium)
            }

            AnimatedVisibility(visible = showAdvancedCoords) {
                Column(
                    modifier = Modifier.padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = startCoordText,
                        onValueChange = {
                            model.requestRouteChange {
                                model.startSearch.clear()
                                startCoordText = it
                                model.invalidateRoute()
                                runCatching {
                                    startPoint = parseGeoPoint(it)
                                }
                            }
                        },
                        label = { Text("Start: lat, lon") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (!model.loopMode.value) OutlinedTextField(
                        value = endCoordText,
                        onValueChange = {
                            model.requestRouteChange {
                                model.endSearch.clear()
                                endCoordText = it
                                model.invalidateRoute()
                                runCatching {
                                    endPoint = parseGeoPoint(it)
                                }
                            }
                        },
                        label = { Text("Meta: lat, lon") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text(
                        text = "Szybki wybór przykładowych tras:",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(top = 4.dp)
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PRESETS.forEach { preset ->
                            SuggestionChip(
                                onClick = {
                                    model.requestRouteChange {
                                        model.clearViaPoints()
                                        model.invalidateRoute()
                                        model.startSearch.clear()
                                        model.endSearch.clear()
                                        startCoordText = preset.start
                                        endCoordText = preset.end
                                        startPoint = parseGeoPoint(preset.start)
                                        endPoint = parseGeoPoint(preset.end)
                                        startQuery = preset.title.split("(").first().trim()
                                        endQuery = preset.title.split("->").last().replace(")", "").trim()
                                    }
                                },
                                label = { Text(preset.title) }
                            )
                        }
                    }
                }
            }
        }
    }

    // Sekcja Preferencji Drogowych
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Preferencje trasy",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Checkbox(
                    checked = model.generateRoadbook.value,
                    onCheckedChange = {
                        model.requestRouteChange {
                            model.generateRoadbook.value = it
                            model.invalidateRoute()
                        }
                    },
                    enabled = !isLoading
                )
                Column {
                    Text("Generuj również roadbook", style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold)
                    Text("Instrukcje ze schematami skrzyżowań na trasie.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Checkbox(
                    checked = model.allowSchengenCrossings.value,
                    onCheckedChange = {
                        model.requestRouteChange {
                            model.allowSchengenCrossings.value = it
                            model.invalidateRoute()
                        }
                    },
                    enabled = !isLoading
                )
                Column(Modifier.weight(1f)) {
                    Text("Zezwalaj na przekraczanie granic w Schengen",
                        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text("Wyłączone: tylko kraj startu. Włączone: Polska, Niemcy, Czechy, Słowacja i Litwa, w zakresie dostępnych map. Pozostałe granice są wykluczone.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Checkbox(
                    checked = allowGravel,
                    onCheckedChange = {
                        model.requestRouteChange {
                            allowGravel = it
                            model.invalidateRoute()
                        }
                    },
                    enabled = !isLoading
                )
                Column {
                    Text(
                        text = "Dopuszczaj drogi szutrowe / nieutwardzone",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                    )
                    Text(
                        text = "Po wyłączeniu pomijamy drogi oznaczone jako nieutwardzone. Brak oznaczenia nawierzchni nie wyklucza drogi.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "✓ Domyślnie omijane są: Autostrady (A), Drogi Ekspresowe (S) oraz Drogi Krajowe (DK).",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }
    }

    TextButton(onClick = { model.selectedTab.value = GeneratorTab.MAPS }) {
        Text(if (model.useOfflineRoads.value) "Mapy offline · Zarządzaj mapami" else "Mapy online · Zmień źródło")
    }
    // Przycisk Generowania i Stan Ładowania na Żywo
    if (isLoading) {
        RouteProgress(liveProgressText)
    } else {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Button(
                onClick = {
                    model.requestRouteChange {
                        scope.launch {
                            model.startSearch.clear()
                            model.endSearch.clear()
                            model.clearViaSearches()
                            val includeRoadbook = model.generateRoadbook.value
                            isLoading = true
                            isError = false
                            statusMessage = null
                            model.routingErrorDetails.value = null
                            currentCandidate = null
                            liveProgressText = "Rozpoczynanie trasowania..."
                            var requestDetails = "Start: $startCoordText; meta: $endCoordText; szuter: $allowGravel"

                            runCatching {
                                // 1. Rozstrzyganie punktu Start
                                var activeStart = startPoint
                                if (activeStart == null) {
                                    if (startQuery.isNotBlank() && !startQuery.startsWith("Punkt z mapy")) {
                                        activeStart = GeocoderHelper.findAddress(applicationContext, startQuery).firstOrNull()?.point
                                            ?: throw IllegalArgumentException("Nie znaleziono miejsca: $startQuery. Wybierz wynik lub wskaż punkt na mapie.")
                                    }
                                }
                                val finalStart = activeStart ?: parseGeoPoint(startCoordText)
                                startPoint = finalStart

                                // 2. Rozstrzyganie punktu Meta
                                var activeEnd = endPoint
                                if (!model.loopMode.value && activeEnd == null) {
                                    if (endQuery.isNotBlank() && !endQuery.startsWith("Punkt z mapy")) {
                                        activeEnd = GeocoderHelper.findAddress(applicationContext, endQuery).firstOrNull()?.point
                                            ?: throw IllegalArgumentException("Nie znaleziono miejsca: $endQuery. Wybierz wynik lub wskaż punkt na mapie.")
                                    }
                                }
                                val finalEnd = if (model.loopMode.value) finalStart else activeEnd ?: parseGeoPoint(endCoordText)
                                if (!model.loopMode.value) endPoint = finalEnd
                                val vias = if (model.loopMode.value) emptyList() else model.viaPoints.value.mapIndexed { index, via ->
                                    requireNotNull(via.point) { "Ustaw Via ${index + 1}: wybierz wynik wyszukiwania lub punkt na mapie." }
                                }

                                val loopPlan = if (model.loopMode.value) LoopRoutePlanner.plan(finalStart,
                                    model.loopDistance.value.trim().replace(',', '.').toDoubleOrNull()
                                        ?: throw IllegalArgumentException("Wpisz długość pętli w kilometrach."), model.loopBearing.value) else null

                                val prefs = RoutePreferences(avoidHighways = true, allowGravel = allowGravel, profile = "motorcycle",
                                    allowSchengenCrossings = model.allowSchengenCrossings.value)
                                requestDetails = "Start: ${finalStart.latitude}, ${finalStart.longitude}; " +
                                    "via: $vias; meta: ${finalEnd.latitude}, ${finalEnd.longitude}; szuter: ${prefs.allowGravel}; Schengen: ${prefs.allowSchengenCrossings}" +
                                    (loopPlan?.let { "; pętla: ${it.targetKm} km; kierunek: ${it.bearing}°" } ?: "")

                                val staged = model.stagedRouting.value && loopPlan == null
                                val automatic = staged && model.automaticStages
                                requestDetails += "; etapami: $staged, automatyczny podział: $automatic"
                                val candidate = kotlinx.coroutines.runInterruptible(Dispatchers.IO) {
                                    RouteCandidateGenerator.generateRealRoadRoute(applicationContext, finalStart, finalEnd, prefs,
                                        offlinePacks = if (model.useOfflineRoads.value && staged) model.offlinePacks.value.map { it.file }
                                        else if (model.useOfflineRoads.value) pl.example.gpxgenerator.offline.packs.RoadPackReader.selectFilesForBounds(
                                            model.offlinePacks.value, loopPlan?.bounds ?: pl.example.gpxgenerator.network.RoadBounds.around(listOf(finalStart) + vias + finalEnd)) else null,
                                        viaPoints = vias, loopPlan = loopPlan, generateRoadbook = includeRoadbook, staged = staged,
                                        automaticStages = automatic,
                                        confirmResourceWarning = { assessment ->
                                            when (kotlinx.coroutines.runBlocking { model.confirmResourceUsage(assessment, model.generateRoadbook.value) }) {
                                                RouteResourceChoice.GENERATE_GPX -> true
                                                RouteResourceChoice.STAGES -> false
                                                RouteResourceChoice.CANCEL -> throw kotlinx.coroutines.CancellationException("Anulowano wyznaczanie trasy.")
                                            }
                                        }
                                    ) { progressMsg ->
                                        scope.launch(Dispatchers.Main) {
                                            liveProgressText = progressMsg
                                        }
                                    }
                                }

                                startPoint = candidate.start
                                startCoordText = String.format(Locale.US, "%.6f, %.6f", candidate.start.latitude, candidate.start.longitude)
                                if (!model.loopMode.value) {
                                    endPoint = candidate.end
                                    endCoordText = String.format(Locale.US, "%.6f, %.6f", candidate.end.latitude, candidate.end.longitude)
                                    model.viaPoints.value = model.viaPoints.value.mapIndexed { index, input ->
                                        input.copy(point = candidate.viaPoints[index], results = emptyList(),
                                            isSearching = false, revision = input.revision + 1)
                                    }
                                }
                                currentCandidate = candidate
                                if (candidate.roadbookSuppressed) model.generateRoadbook.value = false
                                if (model.selectedTab.value == GeneratorTab.PLANNER) model.selectedTab.value = GeneratorTab.ROUTE
                                isError = false
                                statusMessage = null
                                val maxAdjustment = (listOf(candidate.startSnapDistanceKm, candidate.endSnapDistanceKm) + candidate.viaSnapDistancesKm).maxOrNull() ?: 0.0
                                if (maxAdjustment > 0.2) statusMessage =
                                    "Pinezki dopasowano do połączonych dróg. Największe przesunięcie: %.0f m.".format(maxAdjustment * 1000)
                                if (candidate.loopTargetKm != null) {
                                    val difference = (candidate.estimatedDistanceKm / candidate.loopTargetKm - 1) * 100
                                    statusMessage = listOfNotNull(statusMessage, "Pętla: cel %.1f km, różnica %+.0f%%. Powtarzane odcinki około %.0f%%.".format(
                                        candidate.loopTargetKm, difference, (candidate.loopRepeatedFraction ?: 0.0) * 100)).joinToString("\n")
                                    if (kotlin.math.abs(difference) > 20) statusMessage = statusMessage +
                                        "\nNie znaleziono wariantu bliskiego zadanej długości. Spróbuj innego kierunku lub dystansu."
                                }
                            }.onFailure { err ->
                                if (err is kotlinx.coroutines.CancellationException) {
                                    isLoading = false
                                    throw err
                                }
                                if (err is pl.example.gpxgenerator.memory.RouteResourcesException) {
                                    if (err.assessment.level == pl.example.gpxgenerator.memory.RouteResourceLevel.WARNING) {
                                        model.useStagedRouting()
                                        return@onFailure
                                    }
                                    model.resourceLimit.value = err
                                }
                                if (err is pl.example.gpxgenerator.offline.packs.MissingRoadPackCoverage) {
                                    model.missingStageArea.value = err.area
                                    model.showRoutePackSuggestion.value = true
                                    model.selectedTab.value = GeneratorTab.MAPS
                                }
                                isError = true
                                currentCandidate = null
                                val message = err.message?.trim().orEmpty()
                                val summary = message.lineSequence().first().ifBlank { "Nie udało się wyznaczyć trasy." }
                                statusMessage = summary
                                model.routingErrorDetails.value = summary to
                                    listOf(err.javaClass.simpleName, message.substringAfter('\n', ""), requestDetails)
                                        .filter { it.isNotBlank() }.joinToString("\n")
                            }
                            isLoading = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !model.isLocatingStart.value && !isClearingCache && !model.isImportingMap.value && !model.isLoadingCatalog.value && model.roadSourceInitialized.value &&
                    (!model.useOfflineRoads.value || model.offlinePacks.value.isNotEmpty())
            ) {
                Text(if (model.loopMode.value) "Wygeneruj pętlę" else "Wygeneruj trasę po drogach", fontSize = 16.sp, modifier = Modifier.padding(vertical = 4.dp))
            }

            OutlinedButton(
                onClick = {
                    model.requestRouteChange {
                        model.startSearch.clear()
                        model.endSearch.clear()
                        startQuery = "Kraków"
                        endQuery = "Żywiec"
                        startPoint = GeoPoint(49.9961, 20.0358)
                        endPoint = GeoPoint(49.6892, 19.2058)
                        startCoordText = "49.9961, 20.0358"
                        endCoordText = "49.6892, 19.2058"
                        allowGravel = false
                        model.allowSchengenCrossings.value = false
                        model.clearViaPoints()
                        model.loopMode.value = false
                        mapSelectionMode = MapSelectionMode.SET_START
                        model.invalidateRoute()
                        Toast.makeText(context, "Zresetowano punkty i trasę. Cache zachowany.", Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !isClearingCache
            ) {
                Text("Resetuj punkty i trasę")
            }
        }
    }

}

private fun parseGeoPoint(value: String): GeoPoint {
    val numbers = Regex("[-+]?\\d+(?:[.,]\\d+)?").findAll(value).map { it.value.replace(",", ".").toDouble() }.toList()
    require(numbers.size >= 2) {
        "Wprowadź poprawne współrzędne w formacie lat, lon (np. 49.9961, 20.0358)."
    }
    val lat = numbers[0]
    val lon = numbers[1]
    require(lat in -90.0..90.0 && lon in -180.0..180.0) {
        "Współrzędne poza dozwolonym zakresem geograficznym."
    }
    return GeoPoint(lat, lon)
}
