package pl.example.gpxgenerator.ui

import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import pl.example.gpxgenerator.GeneratorTab
import pl.example.gpxgenerator.GeneratorViewModel
import pl.example.gpxgenerator.SavedRoutesViewModel
import pl.example.gpxgenerator.generator.RouteCandidate
import pl.example.gpxgenerator.gpx.SavedRoute
import pl.example.gpxgenerator.gpx.SavedRouteStore
import pl.example.gpxgenerator.gpx.SavedTrack
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.cos

@Composable
internal fun SaveRouteButton(candidate: RouteCandidate, model: GeneratorViewModel, saved: SavedRoutesViewModel) {
    var name by rememberSaveable { mutableStateOf<String?>(null) }
    Button(onClick = {
        val start = model.startQuery.value.substringBefore(',').trim()
        val end = model.endQuery.value.substringBefore(',').trim()
        val base = when {
            candidate.loopTargetKm != null -> if (start.isBlank()) "Pętla" else "Pętla – $start"
            start.isBlank() || end.isBlank() || start == end -> "Trasa %.1f km".format(candidate.estimatedDistanceKm)
            else -> "$start – $end"
        }
        val variants = model.variants.value
        val index = variants.indexOfFirst { it === candidate }
        val suffix = if (variants.size > 1 && index >= 0) " · ${'A' + index}" else ""
        name = base.take(SavedRouteStore.MAX_NAME - suffix.length) + suffix
    }, enabled = !saved.busy, modifier = Modifier.fillMaxWidth()) { Text("Zapisz trasę") }
    val title = name ?: return
    AlertDialog(
        onDismissRequest = { name = null },
        title = { Text("Zapisz trasę") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = {
                    if (it.length <= SavedRouteStore.MAX_NAME && it.none { c -> c.isISOControl() }) name = it
                }, singleLine = true, label = { Text("Nazwa trasy") })
                Text(if (candidate.roadbook != null) "Trasa i roadbook będą dostępne w zakładce „${GeneratorTab.SAVED.label}”."
                    else "Plik GPX znajdziesz w zakładce „${GeneratorTab.SAVED.label}”.", style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {
            TextButton(enabled = title.isNotBlank() && !saved.busy, onClick = {
                name = null
                saved.save(candidate, title, model.loopBearing.value) {
                    if (model.selectedTab.value == GeneratorTab.ROUTE && model.currentCandidate.value === candidate) {
                        model.selectedTab.value = GeneratorTab.SAVED
                    }
                }
            }) { Text("Zapisz") }
        },
        dismissButton = { TextButton(onClick = { name = null }) { Text("Anuluj") } }
    )
}

@Composable
internal fun SavedRoutesTab(saved: SavedRoutesViewModel, model: GeneratorViewModel) {
    val scroll = rememberLazyListState()
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    var seen by rememberSaveable { mutableStateOf<String?>(null) }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    var exporting by rememberSaveable { mutableStateOf<String?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/gpx+xml")) { uri ->
        val id = exporting
        exporting = null
        if (uri != null && id != null) saved.export(id, uri)
    }
    val result by produceState<Result<List<SavedRoute>>?>(null, saved.revision) {
        value = loadSaved { saved.list() }
    }
    val routes = result?.getOrNull()
    LaunchedEffect(routes, saved.newestId) {
        if (routes != null && saved.newestId != seen && routes.firstOrNull()?.id == saved.newestId) {
            seen = saved.newestId
            expanded = null
            scroll.scrollToItem(0)
        }
    }

    LazyColumn(Modifier.fillMaxSize(), state = scroll, contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Zapisane trasy", style = MaterialTheme.typography.headlineSmall)
            if (saved.busy || result == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        when {
            result?.isFailure == true -> item { Text("Nie udało się odczytać listy tras.", color = MaterialTheme.colorScheme.error) }
            routes == null -> Unit
            routes.isEmpty() -> item {
                Text("Po wyznaczeniu trasy wybierz „Zapisz trasę” w zakładce „${GeneratorTab.ROUTE.label}”.")
                TextButton(onClick = { model.selectedTab.value = GeneratorTab.PLANNER }) { Text("Zaplanuj trasę") }
            }
            else -> items(routes, key = { it.id }) { route ->
                val open = expanded == route.id
                Card(Modifier.fillMaxWidth()) {
                    RouteSummary(route, open) { expanded = if (open) null else route.id }
                    if (open) {
                        HorizontalDivider()
                        SavedMap(route, saved, model)
                        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            TextButton(enabled = !saved.busy, onClick = {
                                exporting = route.id
                                export.launch(route.name.replace('/', '-').replace('\\', '-') + ".gpx")
                            }) { Text("Zapisz kopię GPX") }
                            TextButton(enabled = !saved.busy, onClick = { removing = route.id }) {
                                Text("Usuń", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }
    routes?.firstOrNull { it.id == removing }?.let { route ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Usunąć trasę?") },
            text = { Text("Z listy zniknie trasa „${route.name}” wraz z plikiem GPX" +
                (if (route.hasRoadbook) " i roadbookiem" else "") + ". Zapisane kopie pozostaną na urządzeniu.") },
            confirmButton = { TextButton(onClick = {
                removing = null
                expanded = null
                saved.delete(route)
            }) { Text("Usuń", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Anuluj") } }
        )
    }
}

private suspend fun <T> loadSaved(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}

private val dateFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy · HH:mm")

@Composable
private fun RouteSummary(route: SavedRoute, open: Boolean, toggle: () -> Unit) {
    val action = if (open) "Zwiń" else "Rozwiń"
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = action, onClick = toggle)
        .semantics { stateDescription = if (open) "Rozwinięta" else "Zwinięta" }
        .padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        TrackThumbnail(route.preview)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(route.name, style = MaterialTheme.typography.titleMedium)
            val size = Formatter.formatShortFileSize(LocalContext.current, route.sizeBytes)
            Text("%.1f km · %s".format(route.distanceKm, size), style = MaterialTheme.typography.bodyMedium)
            Text(dateFormat.format(Instant.ofEpochMilli(route.savedAt).atZone(ZoneId.systemDefault())),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (route.hasRoadbook) Text("Roadbook", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.tertiary)
            Text(if (open) "Zwiń szczegóły  ▴" else "Pokaż mapę  ▾",
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** Draw the lightweight overview offline. The interactive map is created only on expansion. */
@Composable
private fun TrackThumbnail(coords: DoubleArray) {
    val line = MaterialTheme.colorScheme.primary
    Canvas(Modifier.size(88.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surface)) {
        var north = coords[0]
        var south = north
        var west = coords[1]
        var east = west
        for (i in coords.indices step 2) {
            north = maxOf(north, coords[i])
            south = minOf(south, coords[i])
            west = minOf(west, coords[i + 1])
            east = maxOf(east, coords[i + 1])
        }
        val lonScale = cos(Math.toRadians((north + south) / 2))
        val scale = (size.minDimension - 18.dp.toPx()) / maxOf(north - south, (east - west) * lonScale, 1e-9)
        fun point(i: Int) = Offset(
            center.x + ((coords[i + 1] - (west + east) / 2) * lonScale * scale).toFloat(),
            center.y + (((north + south) / 2 - coords[i]) * scale).toFloat()
        )
        val start = point(0)
        val end = point(coords.size - 2)
        val path = Path().apply {
            moveTo(start.x, start.y)
            for (i in 2 until coords.size step 2) {
                val p = point(i)
                lineTo(p.x, p.y)
            }
        }
        drawPath(path, line, style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round))
        drawCircle(Color(0xFF15803D), 4.dp.toPx(), start)
        if (end != start) drawCircle(Color(0xFFB91C1C), 4.dp.toPx(), end)
    }
}

@Composable
private fun SavedMap(route: SavedRoute, saved: SavedRoutesViewModel, model: GeneratorViewModel) {
    val result by produceState<Result<SavedTrack>?>(null, route.id) {
        value = loadSaved { saved.track(route.id) }
    }
    val track = result?.getOrNull()
    when {
        result == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
        track == null -> Text("Nie udało się wczytać podglądu GPX.", Modifier.padding(12.dp))
        else -> {
            val first = track.points.first()
            OsmMapView(startPoint = first, endPoint = track.points.last().takeIf { it != first },
                routePoints = track.points, selectionMode = MapSelectionMode.VIEW_ONLY, onPointSelected = {},
                viaPoints = track.via.mapIndexed { i, point -> ViaMapPoint(i.toLong(), i + 1, point) },
                modifier = Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(8.dp)))
            Text("© OpenStreetMap contributors · ${track.points.size} pkt GPX",
                modifier = Modifier.padding(start = 12.dp, top = 6.dp), style = MaterialTheme.typography.bodySmall)
            Button(onClick = { saved.open(route, track, model) },
                enabled = !saved.busy && !model.isLoading.value && !model.isLocatingStart.value && !model.isImportingMap.value,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                Text(if (route.hasRoadbook) "Wczytaj trasę z roadbookiem" else "Wczytaj trasę")
            }
        }
    }
}
