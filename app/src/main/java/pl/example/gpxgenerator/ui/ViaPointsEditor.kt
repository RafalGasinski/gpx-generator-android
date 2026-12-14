package pl.example.gpxgenerator.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pl.example.gpxgenerator.GeneratorViewModel
import pl.example.gpxgenerator.generator.ViaRoutePlanner
import pl.example.gpxgenerator.model.CoordinateInput
import java.util.Locale

/** Uniform selectors; the selected via is identified by stable ID rather than its changing index. */
@Composable
fun RoutePointSelector(model: GeneratorViewModel) {
    val enabled = !model.isLoading.value
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((mode, title) in listOf(MapSelectionMode.SET_START to "Start", MapSelectionMode.SET_END to "Meta")) {
                OutlinedButton(onClick = { model.selectRoutePoint(mode) }, enabled = enabled,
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
    val scope = model.taskScope
    val enabled = !model.isLoading.value
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Wyznaczanie trasy", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((staged, title) in listOf(false to "Całość", true to "Etapami")) {
                OutlinedButton(onClick = {
                    if (model.stagedRouting.value != staged) model.requestRouteChange {
                        model.stagedRouting.value = staged
                    }
                }, enabled = enabled, modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor =
                        if (model.stagedRouting.value == staged) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surface)) {
                    Text(title)
                }
            }
        }
        if (model.stagedRouting.value) {
            if (model.viaPoints.value.isNotEmpty()) {
                val split = model.splitLongStages.value
                Row(Modifier.fillMaxWidth().toggleable(split, enabled = enabled, role = Role.Checkbox) { value ->
                    model.requestRouteChange { model.splitLongStages.value = value }
                }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = split, onCheckedChange = null, enabled = enabled)
                    Spacer(Modifier.width(10.dp))
                    Text("Dziel też długie odcinki automatycznie")
                }
            }
            Text(if (model.automaticStages)
                "Aplikacja dobierze miejsca podziału, zachowując Twoje via. Otrzymasz jeden ślad GPX."
            else "Każdy odcinek między punktami obliczymy osobno. Otrzymasz jeden ślad GPX.",
                style = MaterialTheme.typography.bodySmall)
        }
        model.viaPoints.value.forEachIndexed { index, via ->
            key(via.id) {
                val selected = model.mapSelectionMode.value == MapSelectionMode.SET_VIA && model.selectedViaId.value == via.id
                OutlinedCard(border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        AddressSearchField(
                            label = "Via ${index + 1} · adres lub miejsce",
                            query = via.query, enabled = enabled, search = model.viaSearch(via.id), scope = scope,
                            requestChange = model::requestRouteChange,
                            onEdit = { model.editViaQuery(via.id, it) },
                            onSelect = { result ->
                                model.setViaPoint(via.id, result.point, result.displayName)
                                model.selectVia(via.id)
                            },
                            onSubmit = submit@{
                                val coords = try { CoordinateInput.parseOrNull(via.query) }
                                catch (e: IllegalArgumentException) {
                                    model.viaSearch(via.id).clear()
                                    model.isError.value = true
                                    model.statusMessage.value = e.message
                                    return@submit true
                                }
                                if (coords == null) false
                                else {
                                    model.requestRouteChange {
                                        model.setViaPoint(via.id, coords, via.query)
                                        model.selectVia(via.id)
                                    }
                                    true
                                }
                            })
                        Text(via.point?.let { String.format(Locale.US, "Ustawiono: %.6f, %.6f", it.latitude, it.longitude) }
                            ?: "Wybierz podpowiedź, wpisz współrzędne lub wskaż punkt na mapie.", style = MaterialTheme.typography.bodySmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { model.selectVia(via.id) }, enabled = enabled) { Text("Na mapie") }
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = { model.requestRouteChange { model.moveVia(via.id, -1) } }, enabled = enabled && index > 0,
                                modifier = Modifier.semantics { contentDescription = "Przesuń Via ${index + 1} wcześniej" }) { Text("↑") }
                            IconButton(onClick = { model.requestRouteChange { model.moveVia(via.id, 1) } }, enabled = enabled && index < model.viaPoints.value.lastIndex,
                                modifier = Modifier.semantics { contentDescription = "Przesuń Via ${index + 1} później" }) { Text("↓") }
                            TextButton(onClick = { model.requestRouteChange { model.removeVia(via.id) } }, enabled = enabled) { Text("Usuń") }
                        }
                    }
                }
            }
        }
        OutlinedButton(onClick = { model.requestRouteChange { model.addVia() } },
            enabled = enabled && model.viaPoints.value.size < ViaRoutePlanner.MAX_VIA_POINTS,
            modifier = Modifier.fillMaxWidth()) {
            Text("Dodaj punkt via (${model.viaPoints.value.size}/${ViaRoutePlanner.MAX_VIA_POINTS})")
        }
    }
}
