package pl.example.gpxgenerator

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
import pl.example.gpxgenerator.generator.RouteCandidate
import pl.example.gpxgenerator.memory.RoutingMemoryException
import pl.example.gpxgenerator.generator.LoopRoutePlanner
import pl.example.gpxgenerator.ui.RoadbookPreview
import pl.example.gpxgenerator.ui.LoopRouteEditor
import pl.example.gpxgenerator.generator.RouteCandidateGenerator
import pl.example.gpxgenerator.gpx.GpxExporter
import pl.example.gpxgenerator.location.GeocoderHelper
import pl.example.gpxgenerator.location.SearchResultAddress
import pl.example.gpxgenerator.model.GeoPoint
import pl.example.gpxgenerator.model.RoutePreferences
import pl.example.gpxgenerator.routing.NavAppDetector
import pl.example.gpxgenerator.routing.OsmAndHelper
import pl.example.gpxgenerator.routing.OsmAndStatus
import pl.example.gpxgenerator.routing.RouteHandoffResult
import pl.example.gpxgenerator.routing.RouteRequest
import pl.example.gpxgenerator.ui.WebExportActions
import pl.example.gpxgenerator.ui.MapSelectionMode
import pl.example.gpxgenerator.ui.RoutePointSelector
import pl.example.gpxgenerator.ui.ViaPointsEditor
import pl.example.gpxgenerator.ui.ViaMapPoint
import pl.example.gpxgenerator.ui.OsmMapView
import pl.example.gpxgenerator.ui.OfflineRoadSource
import java.util.Locale

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        OsmAndHelper.bindAidlService(this)
        val generatorViewModel = ViewModelProvider(this)[GeneratorViewModel::class.java]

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
                    GeneratorScreen(generatorViewModel, themeMode, onThemeModeChanged)
                }
            }
        }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GeneratorScreen(model: GeneratorViewModel, themeMode: ThemeMode, onThemeModeChanged: (ThemeMode) -> Unit) {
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

    var isSearchingStart by model.isSearchingStart
    var isSearchingEnd by model.isSearchingEnd

    var startSearchResults by model.startSearchResults
    var endSearchResults by model.endSearchResults

    var currentCandidate by model.currentCandidate
    var statusMessage by model.statusMessage
    var isError by model.isError
    var isClearingCache by model.isClearingCache

    val osmandStatus = remember { mutableStateOf(OsmAndHelper.checkOsmAndStatus(context)) }
    val installedNavApps = remember { mutableStateOf(NavAppDetector.getInstalledNavApps(context)) }

    LaunchedEffect(Unit) {
        osmandStatus.value = OsmAndHelper.checkOsmAndStatus(context)
        installedNavApps.value = NavAppDetector.getInstalledNavApps(context)
    }

    fun resetCandidateState() {
        currentCandidate = null
        statusMessage = null
        isError = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Nagłówek aplikacji
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "GPX Generator Motocyklowy",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Przesuwaj pinezki palcem na mapie lub wpisuj miasta, aby wyznaczyć trasy po drogach utwardzonych (bez A, S i DK).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }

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

        LoopRouteEditor(model)

        // Sekcja Wyszukiwarki Adresów i Miejsc
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Wyszukiwarka Adresów i Miejsc",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = startQuery,
                        onValueChange = {
                            startQuery = it
                            startPoint = null
                            resetCandidateState()
                        },
                        label = { Text("Punkt Start (Adres / Miasto)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        enabled = !isLoading
                    )
                    Button(
                        onClick = {
                            scope.launch {
                                isSearchingStart = true
                                val res = GeocoderHelper.findAddress(applicationContext, startQuery)
                                startSearchResults = res
                                isSearchingStart = false
                                if (res.isNotEmpty()) {
                                    val top = res.first()
                                    startPoint = top.point
                                    startCoordText = String.format(Locale.US, "%.4f, %.4f", top.point.latitude, top.point.longitude)
                                    resetCandidateState()
                                } else {
                                    Toast.makeText(applicationContext, "Nie znaleziono adresu dla: $startQuery", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        enabled = !isLoading && !isSearchingStart
                    ) {
                        Text(if (isSearchingStart) "..." else "Szukaj")
                    }
                }

                if (startSearchResults.isNotEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Text("Wybierz lokalizację Startu:", style = MaterialTheme.typography.labelSmall)
                            startSearchResults.forEach { item ->
                                Text(
                                    text = "• ${item.displayName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            startPoint = item.point
                                            startCoordText = String.format(Locale.US, "%.4f, %.4f", item.point.latitude, item.point.longitude)
                                            startQuery = item.displayName.split(",").firstOrNull() ?: item.displayName
                                            startSearchResults = emptyList()
                                            resetCandidateState()
                                        }
                                        .padding(vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                if (!model.loopMode.value) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = endQuery,
                            onValueChange = {
                                endQuery = it
                                endPoint = null
                                resetCandidateState()
                            },
                            label = { Text("Punkt Meta (Adres / Miasto)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            enabled = !isLoading
                        )
                        Button(
                            onClick = {
                                scope.launch {
                                    isSearchingEnd = true
                                    val res = GeocoderHelper.findAddress(applicationContext, endQuery)
                                    endSearchResults = res
                                    isSearchingEnd = false
                                    if (res.isNotEmpty()) {
                                        val top = res.first()
                                        endPoint = top.point
                                        endCoordText = String.format(Locale.US, "%.4f, %.4f", top.point.latitude, top.point.longitude)
                                        resetCandidateState()
                                    } else {
                                        Toast.makeText(applicationContext, "Nie znaleziono adresu dla: $endQuery", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            enabled = !isLoading && !isSearchingEnd
                        ) {
                            Text(if (isSearchingEnd) "..." else "Szukaj")
                        }
                    }

                    if (endSearchResults.isNotEmpty()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(8.dp)) {
                                Text("Wybierz lokalizację Mety:", style = MaterialTheme.typography.labelSmall)
                                endSearchResults.forEach { item ->
                                    Text(
                                        text = "• ${item.displayName}",
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                endPoint = item.point
                                                endCoordText = String.format(Locale.US, "%.4f, %.4f", item.point.latitude, item.point.longitude)
                                                endQuery = item.displayName.split(",").firstOrNull() ?: item.displayName
                                                endSearchResults = emptyList()
                                                resetCandidateState()
                                            }
                                            .padding(vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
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
                    endPoint = if (model.loopMode.value) null else endPoint,
                    routeCandidate = currentCandidate,
                    selectionMode = if (isLoading) MapSelectionMode.VIEW_ONLY else if (model.loopMode.value) MapSelectionMode.SET_START else mapSelectionMode,
                    viaPoints = if (model.loopMode.value) currentCandidate?.viaPoints?.mapIndexed { index, point -> ViaMapPoint(-index.toLong() - 1, index + 1, point) }.orEmpty() else model.viaPoints.value.mapIndexedNotNull { index, via -> via.point?.let { ViaMapPoint(via.id, index + 1, it) } },
                    selectedViaId = model.selectedViaId.value,
                    onViaPointSet = { id, point -> model.setViaPoint(id, point) },
                    onMarkerSelected = { mode, id ->
                        if (mode == MapSelectionMode.SET_VIA && id != null) model.selectVia(id)
                        else mapSelectionMode = mode
                    },
                    onPointSelected = { clickedPt ->
                        resetCandidateState()
                        if (model.loopMode.value || mapSelectionMode == MapSelectionMode.SET_START) {
                            startPoint = clickedPt
                            startCoordText = String.format(Locale.US, "%.4f, %.4f", clickedPt.latitude, clickedPt.longitude)
                            startQuery = "Punkt z mapy"
                        } else if (mapSelectionMode == MapSelectionMode.SET_END) {
                            endPoint = clickedPt
                            endCoordText = String.format(Locale.US, "%.4f, %.4f", clickedPt.latitude, clickedPt.longitude)
                            endQuery = "Punkt z mapy"
                        } else if (mapSelectionMode == MapSelectionMode.SET_VIA) {
                            model.selectedViaId.value?.let { model.setViaPoint(it, clickedPt) }
                        }
                    },
                    onStartPointSet = { draggedPt ->
                        resetCandidateState()
                        startPoint = draggedPt
                        startCoordText = String.format(Locale.US, "%.4f, %.4f", draggedPt.latitude, draggedPt.longitude)
                        startQuery = "Przesunięty Start"
                    },
                    onEndPointSet = { draggedPt ->
                        resetCandidateState()
                        endPoint = draggedPt
                        endCoordText = String.format(Locale.US, "%.4f, %.4f", draggedPt.latitude, draggedPt.longitude)
                        endQuery = "Przesunięta Meta"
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
                        text = "⚙️ Zaawansowane: Ręczne współrzędne (lat, lon)",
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
                                startCoordText = it
                                resetCandidateState()
                                runCatching {
                                    startPoint = parseGeoPoint(it)
                                }
                            },
                            label = { Text("Start: lat, lon") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (!model.loopMode.value) OutlinedTextField(
                            value = endCoordText,
                            onValueChange = {
                                endCoordText = it
                                resetCandidateState()
                                runCatching {
                                    endPoint = parseGeoPoint(it)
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
                                        model.clearViaPoints()
                                        resetCandidateState()
                                        startCoordText = preset.start
                                        endCoordText = preset.end
                                        startPoint = parseGeoPoint(preset.start)
                                        endPoint = parseGeoPoint(preset.end)
                                        startQuery = preset.title.split("(").first().trim()
                                        endQuery = preset.title.split("->").last().replace(")", "").trim()
                                    },
                                    label = { Text(preset.title) }
                                )
                            }
                        }
                    }
                }
            }
        }

        OfflineRoadSource(model, onSourceChanged = { resetCandidateState() })

        // Sekcja Preferencji Drogowych
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Ustawienia i Preferencje Drogowe",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Profil nawigacji:")
                    AssistChip(
                        onClick = {},
                        label = { Text("Motocykl (motorcycle)") }
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Checkbox(
                        checked = model.generateRoadbook.value,
                        onCheckedChange = {
                            model.generateRoadbook.value = it
                            resetCandidateState()
                        },
                        enabled = !isLoading
                    )
                    Column {
                        Text("Generuj również roadbook", style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold)
                        Text("Siatka instrukcji ze schematami skrzyżowań (MVP). Wymaga dodatkowego przetwarzania.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Checkbox(
                        checked = model.allowSchengenCrossings.value,
                        onCheckedChange = {
                            model.allowSchengenCrossings.value = it
                            resetCandidateState()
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
                            allowGravel = it
                            resetCandidateState()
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

        // Przycisk Generowania i Stan Ładowania na Żywo
        if (isLoading) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(36.dp))
                    Column {
                        Text(
                            text = "Wyznaczanie trasy na żywo:",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = liveProgressText,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        } else {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = {
                        scope.launch {
                            val includeRoadbook = model.generateRoadbook.value
                            isLoading = true
                            isError = false
                            statusMessage = null
                            currentCandidate = null
                            liveProgressText = "Rozpoczynanie trasowania..."
                            var requestDetails = "Start: $startCoordText; meta: $endCoordText; szuter: $allowGravel"

                            runCatching {
                                // 1. Rozstrzyganie punktu Start
                                var activeStart = startPoint
                                if (activeStart == null) {
                                    if (startQuery.isNotBlank() && !startQuery.startsWith("Punkt z mapy")) {
                                        activeStart = GeocoderHelper.findAddress(applicationContext, startQuery).firstOrNull()?.point
                                    }
                                }
                                val finalStart = activeStart ?: parseGeoPoint(startCoordText)
                                startPoint = finalStart

                                // 2. Rozstrzyganie punktu Meta
                                var activeEnd = endPoint
                                if (!model.loopMode.value && activeEnd == null) {
                                    if (endQuery.isNotBlank() && !endQuery.startsWith("Punkt z mapy")) {
                                        activeEnd = GeocoderHelper.findAddress(applicationContext, endQuery).firstOrNull()?.point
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

                                if (model.useOfflineRoads.value) {
                                    val bounds = loopPlan?.bounds ?: pl.example.gpxgenerator.network.RoadBounds.around(listOf(finalStart)+vias+finalEnd)
                                    if (!pl.example.gpxgenerator.offline.packs.RoadPackReader.covers(bounds,model.offlinePacks.value.map { it.bounds })) {
                                        model.showRoutePackSuggestion.value = true
                                        throw java.io.IOException("Brak kompletu danych offline. W sekcji danych drogowych wybierz „Dobierz dane do aktualnej trasy”.")
                                    }
                                }

                                val candidate = withContext(Dispatchers.IO) {
                                    RouteCandidateGenerator.generateRealRoadRoute(applicationContext, finalStart, finalEnd, prefs,
                                        offlinePacks = if (model.useOfflineRoads.value) pl.example.gpxgenerator.offline.packs.RoadPackReader.selectFilesForBounds(
                                            model.offlinePacks.value, loopPlan?.bounds ?: pl.example.gpxgenerator.network.RoadBounds.around(listOf(finalStart) + vias + finalEnd)) else null,
                                        viaPoints = vias, loopPlan = loopPlan, generateRoadbook = includeRoadbook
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
                                isError = false
                                val sourceTag = if (candidate.offlineDiagnostics != null) "Paczki OSM offline"
                                    else if (candidate.fromCache) "⚡ Cache" else "🌐 Network"
                                val totalSec = candidate.executionTimeMs / 1000.0
                                statusMessage = "Pomyślnie wyznaczono trasę! [$sourceTag w %.2f s]. Dystans: %.1f km.".format(
                                    totalSec,
                                    candidate.estimatedDistanceKm
                                )
                                val maxAdjustment = (listOf(candidate.startSnapDistanceKm, candidate.endSnapDistanceKm) + candidate.viaSnapDistancesKm).maxOrNull() ?: 0.0
                                if (maxAdjustment > 0.2) statusMessage = statusMessage +
                                    "\nPinezki dopasowano do połączonych dróg. Największe przesunięcie: %.0f m.".format(maxAdjustment * 1000)
                                if (candidate.loopTargetKm != null) {
                                    val difference = (candidate.estimatedDistanceKm / candidate.loopTargetKm - 1) * 100
                                    statusMessage = statusMessage + "\nPętla: cel %.1f km, różnica %+.0f%%. Powtarzane odcinki około %.0f%%.".format(
                                        candidate.loopTargetKm, difference, (candidate.loopRepeatedFraction ?: 0.0) * 100)
                                    if (kotlin.math.abs(difference) > 20) statusMessage = statusMessage +
                                        "\nNie znaleziono wariantu bliskiego zadanej długości. Spróbuj innego kierunku lub dystansu."
                                }
                            }.onFailure { err ->
                                if (err is kotlinx.coroutines.CancellationException) throw err
                                isError = true
                                currentCandidate = null
                                statusMessage = if (err is RoutingMemoryException) err.message
                                    else "Błąd trasowania [${err.javaClass.simpleName}]: ${err.message}\n$requestDetails"
                            }
                            isLoading = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isClearingCache && !model.isImportingMap.value && !model.isLoadingCatalog.value && model.roadSourceInitialized.value &&
                        (!model.useOfflineRoads.value || model.offlinePacks.value.isNotEmpty())
                ) {
                    Text(if (model.loopMode.value) "Wygeneruj pętlę" else "Wygeneruj trasę po drogach", fontSize = 16.sp, modifier = Modifier.padding(vertical = 4.dp))
                }

                OutlinedButton(
                    onClick = {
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
                        resetCandidateState()
                        Toast.makeText(context, "Zresetowano punkty i trasę. Cache zachowany.", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isClearingCache
                ) {
                    Text("Resetuj punkty i trasę")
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

        // Podsumowanie wygenerowanej trasy i Diagnostyka Zasobów
        currentCandidate?.let { candidate ->
            candidate.roadbook?.let { book -> RoadbookPreview(book, candidate.roadbookTimeMs) }
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Podsumowanie Rzeczywistej Trasy",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                    Text(
                        text = "• Szacowana długość trasy: %.1f km".format(candidate.estimatedDistanceKm),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                    Text(
                        text = "• Geometria drogi GPX: ${candidate.trackPointCount} punktów śladu (<trkpt>)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                    Text(
                        text = "• Trasę dopasowano do drogi: start %.0f m, meta %.0f m od pinezek. GPX zaczyna się i kończy na drodze.".format(
                            candidate.startSnapDistanceKm * 1000,
                            candidate.endSnapDistanceKm * 1000
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                    if (candidate.viaPoints.isNotEmpty()) {
                        Text("• Via po kolei: " + candidate.viaSnapDistancesKm.mapIndexed { index, distance ->
                            "${index + 1}: %.0f m od pinezki".format(distance * 1000)
                        }.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

                    Text(
                        text = "Diagnostyka Zasobów i Wydajności:",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )

                    val payloadKb = candidate.payloadSizeBytes / 1024.0
                    val payloadMb = payloadKb / 1024.0
                    val payloadText = if (candidate.offlineDiagnostics != null) {
                        "0 B (drogi z lokalnych paczek OSM)"
                    } else if (candidate.fromCache) {
                        "0 KB (Odczytano z pamięci podręcznej)"
                    } else if (payloadMb >= 1.0) {
                        "%.2f MB (%d B)".format(payloadMb, candidate.payloadSizeBytes)
                    } else {
                        "%.1f KB (%d B)".format(payloadKb, candidate.payloadSizeBytes)
                    }

                    val totalSec = candidate.executionTimeMs / 1000.0
                    val fetchSec = candidate.fetchTimeMs / 1000.0

                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "🌐 Odczytana treść HTTP (wszystkie próby): $payloadText",
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            candidate.heapUsage?.let { heap ->
                                val mib = 1024.0 * 1024.0
                                Text(
                                    text = "🧠 Sterta Java/Kotlin: przed %.1f MiB → po %.1f MiB (różnica %+.1f MiB)".format(
                                        heap.beforeBytes / mib, heap.afterBytes / mib, heap.differenceBytes / mib),
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold)
                                )
                                Text(
                                    text = "Zaobserwowane maksimum: %.1f MiB; limit sterty: %.0f MiB (próbki co %d ms)".format(
                                        heap.sampledMaxBytes / mib, heap.limitBytes / mib, heap.intervalMs),
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text("Pomiar sterty całej aplikacji; nie obejmuje pamięci natywnej. Krótkie skoki mogą nie trafić w próbkę.",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            Text(
                                text = "⏱️ Czas łączny: %.2f s | Przygotowanie danych: %.2f s".format(totalSec, fetchSec),
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = "Granice: %.3f s | Budowanie grafu: %.3f s | Dopasowanie punktów: %.3f s | A*: %.3f s".format(
                                    candidate.borderPreparationTimeMs / 1000.0, candidate.graphBuildTimeMs / 1000.0, candidate.snapTimeMs / 1000.0, candidate.aStarTimeMs / 1000.0),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                text = if (candidate.graphAreaInsideBorders) "Granice grafu: cały obszar dozwolony"
                                    else "Granice grafu: kontrola poszczególnych odcinków",
                                style = MaterialTheme.typography.bodySmall
                            )
                            candidate.offlineDiagnostics?.let { diagnostics ->
                                SelectionContainer {
                                    Text(diagnostics.describe(), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            candidate.overpassDiagnostics?.let { diagnostics ->
                                diagnostics.download?.let { download ->
                                    Text(
                                        text = "Obszar: ${download.completedParts}/${download.plannedParts} fragmentów " +
                                            "(z cache ${download.cachedParts}, pobrane ${download.downloadedParts})",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                diagnostics.cache?.let { cache ->
                                    Text(text = cache.summary(), style = MaterialTheme.typography.bodySmall)
                                }
                                var showDetails by remember(candidate) { mutableStateOf(false) }
                                TextButton(onClick = { showDetails = !showDetails }) {
                                    Text(if (showDetails) "Ukryj szczegóły pobierania" else "Szczegóły pobierania")
                                }
                                if (showDetails) {
                                    SelectionContainer {
                                        Text(
                                            text = diagnostics.describe() + if (candidate.fromCache) "\nCache — bez prób HTTP." else "",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                    // SEKCJA 1: Otwórz w Aplikacji (Natywne nawigacje w telefonie)
                    val appsList = installedNavApps.value
                    if (appsList.isNotEmpty()) {
                        Text(
                            text = "📱 Otwórz w aplikacji:",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )

                        val primaryApp = appsList.first()
                        val otherApps = appsList.drop(1)

                        Button(
                            onClick = {
                                val (_, uri) = GpxExporter.saveGpxFile(context, candidate)
                                if (primaryApp.isOsmAnd) {
                                    scope.launch {
                                        val req = RouteRequest(
                                            start = candidate.start,
                                            end = candidate.end,
                                            intermediates = candidate.viaPoints,
                                            profile = "motorcycle"
                                        )
                                        val res = OsmAndHelper.handoffRoute(context, req, uri)
                                        when (res) {
                                            is RouteHandoffResult.Success -> {
                                                isError = false
                                                statusMessage = "${res.message} [Metoda: ${res.method}]"
                                            }
                                            is RouteHandoffResult.Failed -> {
                                                isError = true
                                                statusMessage = res.reason
                                            }
                                        }
                                    }
                                } else {
                                    val msg = NavAppDetector.openInApp(context, primaryApp, uri)
                                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Otwórz w ${primaryApp.displayName}")
                        }

                        if (otherApps.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                otherApps.forEach { app ->
                                    OutlinedButton(
                                        onClick = {
                                            val (_, uri) = GpxExporter.saveGpxFile(context, candidate)
                                            val msg = NavAppDetector.openInApp(context, app, uri)
                                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                        }
                                    ) {
                                        Text(app.displayName)
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    WebExportActions(candidate, model)

                    Spacer(modifier = Modifier.height(4.dp))

                    // Uniwersalny Przycisk Udostępniania GPX
                    OutlinedButton(
                        onClick = {
                            val (_, uri) = GpxExporter.saveGpxFile(context, candidate)
                            GpxExporter.shareGpxFile(context, uri)
                            Toast.makeText(context, "Zapisano plik GPX do udostępnienia.", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("📤 Udostępnij plik GPX")
                    }
                }
            }
        }

        // Komunikat statusu / błędu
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
