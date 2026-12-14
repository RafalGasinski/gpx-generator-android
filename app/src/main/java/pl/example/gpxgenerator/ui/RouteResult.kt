package pl.example.gpxgenerator.ui

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.example.gpxgenerator.GeneratorViewModel
import pl.example.gpxgenerator.SavedRoutesViewModel
import pl.example.gpxgenerator.generator.RouteCandidate
import pl.example.gpxgenerator.gpx.GpxExporter
import pl.example.gpxgenerator.routing.*

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RouteResult(candidate: RouteCandidate, model: GeneratorViewModel, appsList: List<NavAppInfo>,
                         saved: SavedRoutesViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isError by model.isError
    var statusMessage by model.statusMessage

    candidate.resourceWarning?.let {
        Text("Trasa o wysokim zużyciu pamięci. Przy kolejnych próbach zalecane jest wyznaczanie etapami.",
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
    }
    if (candidate.roadbookSuppressed) Text("Roadbook wyłączono ze względu na rozmiar grafu.",
        style = MaterialTheme.typography.bodySmall)
    candidate.savedGpx?.let { Text(it.name, style = MaterialTheme.typography.titleLarge) }
    Text("%.1f km".format(candidate.estimatedDistanceKm), style = MaterialTheme.typography.headlineMedium)
    if (candidate.stages.isNotEmpty()) {
        val helpers = candidate.stages.count { it.helper }
        Text("Etapy ${candidate.stages.size}  ·  Via ${candidate.viaPoints.size}  ·  Automatyczne podziały $helpers",
            style = MaterialTheme.typography.bodySmall)
    }
    RouteVariants(candidate, model)
    if (model.isLoading.value) return
    if (candidate.savedGpx == null) SaveRouteButton(candidate, model, saved)
    else Text("Wczytano z zapisanych · ${candidate.trackPointCount} pkt GPX", style = MaterialTheme.typography.bodyMedium)
    candidate.roadbook?.let { RoadbookPreview(it) }
    var preparingGpx by remember { mutableStateOf(false) }
    fun openGpx(app: NavAppInfo?) {
        if (preparingGpx) return
        preparingGpx = true
        scope.launch {
            try {
                val uri = withContext(Dispatchers.IO) {
                    GpxExporter.saveGpxFile(context, candidate).second
                }
                if (model.currentCandidate.value !== candidate) return@launch
                when {
                    app == null -> {
                        GpxExporter.shareGpxFile(context, uri)
                        Toast.makeText(context, "Zapisano plik GPX do udostępnienia.", Toast.LENGTH_SHORT).show()
                    }
                    app.isOsmAnd && app == appsList.firstOrNull() -> {
                        val req = RouteRequest(start = candidate.start, end = candidate.end,
                            intermediates = candidate.viaPoints, profile = "motorcycle")
                        val res = OsmAndHelper.handoffRoute(context, req, uri)
                        isError = res is RouteHandoffResult.Failed
                        statusMessage = when (res) {
                            is RouteHandoffResult.Success -> res.message
                            is RouteHandoffResult.Failed -> res.reason
                        }
                    }
                    else -> {
                        val msg = NavAppDetector.openInApp(context, app, uri)
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: java.io.IOException) {
                Toast.makeText(context, "Nie udało się przygotować pliku GPX.", Toast.LENGTH_LONG).show()
            } finally {
                preparingGpx = false
            }
        }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (appsList.isNotEmpty()) {
                Text(
                    text = "Otwórz w aplikacji",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )

                val primaryApp = appsList.first()
                val otherApps = appsList.drop(1)

                Button(
                    onClick = { openGpx(primaryApp) },
                    enabled = !preparingGpx,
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
                            OutlinedButton(onClick = { openGpx(app) }, enabled = !preparingGpx) {
                                Text(app.displayName)
                            }
                        }
                    }
                }
                if (NavAppDetector.BEELINE in appsList) {
                    val tooLong = candidate.estimatedDistanceKm >= 1500.0
                    Text(
                        text = if (tooLong) "Beeline wymaga trasy krótszej niż 1500 km w trybie Turn-by-turn."
                            else "W Beeline wybierz Turn-by-turn, aby otrzymać wskazówki skrętu. Sprawdź przebieg po imporcie. Limit GPX to 4 MB.",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (tooLong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            WebExportActions(candidate, model)

            Spacer(modifier = Modifier.height(4.dp))

            // Uniwersalny Przycisk Udostępniania GPX
            OutlinedButton(
                onClick = { openGpx(null) },
                enabled = !preparingGpx,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Udostępnij plik GPX")
            }
        }
    }
    if (candidate.savedGpx != null) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { expanded = !expanded }) {
        Text(if (expanded) "Ukryj diagnostykę trasy" else "Pokaż diagnostykę trasy")
    }
    if (expanded) {
        if (model.variants.value.indexOfFirst { it === candidate } > 0) {
            Text("Czas łączny, dane i pamięć dotyczą całego wyszukiwania alternatyw. Czasy A* i roadbooka dotyczą wybranego wariantu.",
                style = MaterialTheme.typography.bodySmall)
        }
        RouteDiagnostics(candidate)
    }
}

@Composable
private fun RouteDiagnostics(candidate: RouteCandidate) {
    val context = LocalContext.current
    val memoryManager = remember(context) {
        context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "• Geometria drogi GPX: ${candidate.trackPointCount} punktów śladu (<trkpt>)",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = "• Trasę dopasowano do drogi: start %.0f m, meta %.0f m od pinezek. GPX zaczyna się i kończy na drodze.".format(
                candidate.startSnapDistanceKm * 1000,
                candidate.endSnapDistanceKm * 1000
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        if (candidate.viaPoints.isNotEmpty()) {
            Text("• Via po kolei: " + candidate.viaSnapDistancesKm.mapIndexed { index, distance ->
                "${index + 1}: %.0f m od pinezki".format(distance * 1000)
            }.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
        }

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
                if (candidate.stages.isNotEmpty()) {
                    Text("Wyznaczono etapami · ${candidate.stages.size} etapów",
                        style = MaterialTheme.typography.bodySmall)
                    Text("Liczniki paczek, węzłów i dróg poniżej są sumą odczytów etapów.",
                        style = MaterialTheme.typography.bodySmall)
                    for (stage in candidate.stages) {
                        val peak = stage.heapUsage?.sampledMaxBytes?.let { "%.1f MiB".format(it / 1048576.0) } ?: "brak pomiaru"
                        Text("Etap ${stage.number} · %.2f s · maksimum $peak".format(stage.executionTimeMs / 1000.0),
                            style = MaterialTheme.typography.bodySmall)
                        stage.offlineDiagnostics?.let { Text("${it.nodes} węzłów · ${it.ways} dróg",
                            style = MaterialTheme.typography.bodySmall) }
                        stage.heapUsage?.stageMaxBytes?.forEach { (name, peakBytes) ->
                            Text("  $name · %.1f MiB".format(peakBytes / 1048576.0),
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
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
                    Text(
                        "Przydział Androida · standardowy ${memoryManager.memoryClass} MiB · " +
                            "rozszerzony (largeHeap) ${memoryManager.largeMemoryClass} MiB",
                        style = MaterialTheme.typography.bodySmall
                    )
                    val thresholds = remember(heap.limitBytes) {
                        pl.example.gpxgenerator.memory.RouteResourcePolicy.assess(0, 0, heap.limitBytes)
                    }
                    Text("Próg ostrzeżenia · %,d węzłów lub %,d dróg".format(thresholds.warningNodes, thresholds.warningWays),
                        style = MaterialTheme.typography.bodySmall)
                    Text("Wymagane etapy powyżej · %,d węzłów lub %,d dróg".format(thresholds.maximumNodes, thresholds.maximumWays),
                        style = MaterialTheme.typography.bodySmall)
                    for ((stage, maximum) in heap.stageMaxBytes) {
                        Text("$stage · maksimum %.1f MiB".format(maximum / mib),
                            style = MaterialTheme.typography.bodySmall)
                    }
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
                    var showDetails by rememberSaveable { mutableStateOf(false) }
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

        candidate.roadbook?.let {
            Text("Generowanie roadbooka: %.2f s".format(candidate.roadbookTimeMs / 1000.0),
                style = MaterialTheme.typography.bodySmall)
        }
    }
}
