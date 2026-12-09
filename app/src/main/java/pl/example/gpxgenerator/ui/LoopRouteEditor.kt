package pl.example.gpxgenerator.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import pl.example.gpxgenerator.GeneratorViewModel

@Composable
fun LoopRouteEditor(model: GeneratorViewModel) {
    val enabled = !model.isLoading.value
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !model.loopMode.value, enabled = enabled, label = { Text("Start → Meta") },
                    onClick = { model.loopMode.value = false; model.currentCandidate.value = null; model.statusMessage.value = null })
                FilterChip(selected = model.loopMode.value, enabled = enabled, label = { Text("Pętla") },
                    onClick = { model.endSearch.clear(); model.loopMode.value = true; model.mapSelectionMode.value = MapSelectionMode.SET_START
                        model.currentCandidate.value = null; model.statusMessage.value = null })
            }
            if (model.loopMode.value) {
                OutlinedTextField(value = model.loopDistance.value, enabled = enabled, singleLine = true,
                    onValueChange = { model.loopDistance.value = it; model.currentCandidate.value = null; model.statusMessage.value = null },
                    label = { Text("Docelowa długość (10–200 km)") }, modifier = Modifier.fillMaxWidth())
                Text("Kierunek wycieczki")
                val directions = listOf("N" to 0.0, "NE" to 45.0, "E" to 90.0, "SE" to 135.0,
                    "S" to 180.0, "SW" to 225.0, "W" to 270.0, "NW" to 315.0)
                directions.chunked(4).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { (label, bearing) ->
                            FilterChip(selected = model.loopBearing.value == bearing, enabled = enabled,
                                modifier = Modifier.weight(1f), label = { Text(label) }, onClick = {
                                    model.loopBearing.value = bearing; model.currentCandidate.value = null; model.statusMessage.value = null
                                })
                        }
                    }
                }
                Text("Powrót do Startu. Kierunek określa obszar wycieczki, a długość jest przybliżona. Punkty pomocnicze dobieramy automatycznie.",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
