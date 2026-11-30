package pl.example.gpxgenerator.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pl.example.gpxgenerator.GeneratorViewModel
import pl.example.gpxgenerator.generator.ViaRoutePlanner
import pl.example.gpxgenerator.location.GeocoderHelper
import pl.example.gpxgenerator.model.CoordinateInput
import java.util.Locale

/** Uniform selectors; the selected via is identified by stable ID rather than its changing index. */
@Composable
fun RoutePointSelector(model: GeneratorViewModel) {
    val enabled = !model.isLoading.value
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((mode, title) in listOf(MapSelectionMode.SET_START to "Start", MapSelectionMode.SET_END to "Meta")) {
                OutlinedButton(onClick = { model.mapSelectionMode.value = mode }, enabled = enabled,
                    modifier = Modifier.weight(1f).height(48.dp),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor =
                        if (model.mapSelectionMode.value == mode) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface),
                    contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (model.viaPoints.value.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                model.viaPoints.value.forEachIndexed { index, via ->
                    val selected = model.mapSelectionMode.value == MapSelectionMode.SET_VIA && model.selectedViaId.value == via.id
                    OutlinedButton(onClick = { model.selectVia(via.id) }, enabled = enabled,
                        modifier = Modifier.weight(1f).height(44.dp).semantics { contentDescription = "Wybierz Via ${index + 1} na mapie" },
                        contentPadding = PaddingValues(0.dp),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor =
                            if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)) {
                        Text("${index + 1}", maxLines = 1)
                    }
                }
            }
        }
        val target = when (model.mapSelectionMode.value) {
            MapSelectionMode.SET_START -> "Start"
            MapSelectionMode.SET_END -> "Metę"
            MapSelectionMode.SET_VIA -> "Via ${model.viaPoints.value.indexOfFirst { it.id == model.selectedViaId.value } + 1}"
            MapSelectionMode.VIEW_ONLY -> "punkt"
        }
        Text("Dotknij mapy, aby ustawić $target. Pinezki można przeciągać.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun ViaPointsEditor(model: GeneratorViewModel) {
    val app = LocalContext.current.applicationContext
    val scope = model.taskScope
    val enabled = !model.isLoading.value
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        model.viaPoints.value.forEachIndexed { index, via ->
            key(via.id) {
                val selected = model.mapSelectionMode.value == MapSelectionMode.SET_VIA && model.selectedViaId.value == via.id
                OutlinedCard(border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = via.query, onValueChange = { model.editViaQuery(via.id, it) },
                                label = { Text("Via ${index + 1}") },
                                placeholder = { Text("Miejscowość lub lat, lon", maxLines = 1, overflow = TextOverflow.Ellipsis) }, singleLine = true,
                                enabled = enabled, modifier = Modifier.weight(1f))
                            TextButton(enabled = enabled && !via.isSearching && via.query.isNotBlank(), onClick = {
                                val coords = try { CoordinateInput.parseOrNull(via.query) }
                                    catch (e: IllegalArgumentException) {
                                        model.isError.value = true
                                        model.statusMessage.value = e.message
                                        return@TextButton
                                    }
                                if (coords != null) model.setViaPoint(via.id, coords, via.query)
                                else scope.launch {
                                    val request = model.beginViaSearch(via.id) ?: return@launch
                                    try {
                                        val results = GeocoderHelper.findAddress(app, request.query)
                                        val accepted = model.finishViaSearch(request.id, request.revision, results)
                                        if (results.isEmpty() && accepted && !model.isLoading.value) {
                                            model.isError.value = true
                                            val number = model.viaPoints.value.indexOfFirst { it.id == request.id } + 1
                                            model.statusMessage.value = "Nie znaleziono miejsca dla Via $number. Wpisz współrzędne lub wskaż punkt na mapie."
                                        }
                                    } catch (e: Exception) {
                                        if (e is CancellationException) throw e
                                        val accepted = model.finishViaSearch(request.id, request.revision, emptyList())
                                        if (accepted && !model.isLoading.value) {
                                            model.isError.value = true
                                            model.statusMessage.value = "Błąd wyszukiwania via: ${e.message}"
                                        }
                                    }
                                }
                            }) { Text(if (via.isSearching) "…" else "Ustaw") }
                        }
                        via.results.take(5).forEach { result ->
                            Text(result.displayName, style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.fillMaxWidth().clickable(enabled = enabled) {
                                    model.setViaPoint(via.id, result.point, result.displayName)
                                }.padding(vertical = 8.dp))
                        }
                        Text(via.point?.let { String.format(Locale.US, "Ustawiono: %.6f, %.6f", it.latitude, it.longitude) }
                            ?: "Wybierz wynik wyszukiwania lub ustaw punkt na mapie.", style = MaterialTheme.typography.bodySmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { model.selectVia(via.id) }, enabled = enabled) { Text("Na mapie") }
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = { model.moveVia(via.id, -1) }, enabled = enabled && index > 0,
                                modifier = Modifier.semantics { contentDescription = "Przesuń Via ${index + 1} wcześniej" }) { Text("↑") }
                            IconButton(onClick = { model.moveVia(via.id, 1) }, enabled = enabled && index < model.viaPoints.value.lastIndex,
                                modifier = Modifier.semantics { contentDescription = "Przesuń Via ${index + 1} później" }) { Text("↓") }
                            TextButton(onClick = { model.removeVia(via.id) }, enabled = enabled) { Text("Usuń") }
                        }
                    }
                }
            }
        }
        OutlinedButton(onClick = { model.addVia() },
            enabled = enabled && model.viaPoints.value.size < ViaRoutePlanner.MAX_VIA_POINTS,
            modifier = Modifier.fillMaxWidth()) {
            Text("Dodaj punkt via (${model.viaPoints.value.size}/${ViaRoutePlanner.MAX_VIA_POINTS})")
        }
    }
}
