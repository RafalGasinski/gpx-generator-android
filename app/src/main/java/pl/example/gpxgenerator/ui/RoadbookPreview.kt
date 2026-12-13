package pl.example.gpxgenerator.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import pl.example.gpxgenerator.R
import pl.example.gpxgenerator.roadbook.*
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun RoadbookPreview(book: Roadbook) {
    var open by rememberSaveable(book) { mutableStateOf(false) }
    var selected by rememberSaveable(book) { mutableIntStateOf(-1) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Roadbook", style = MaterialTheme.typography.titleMedium)
            Text("${book.instructions.size} instrukcji · ${km(book.totalDistanceKm)} km")
            Button(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) { Text("Otwórz roadbook") }
        }
    }
    if (open) {
        Dialog(onDismissRequest = { open = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Column(Modifier.safeDrawingPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Roadbook · ${book.instructions.size}", style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { open = false }) { Text("Zamknij") }
                    }
                    Text(book.warnings.joinToString("\n"), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Czytaj od lewej do prawej. Dotknij okienka, aby powiększyć.", style = MaterialTheme.typography.bodySmall)
                    LazyVerticalGrid(columns = GridCells.Adaptive(128.dp), modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        itemsIndexed(book.instructions, key = { _, note -> note.number }) { index, note ->
                            InstructionCell(note, onClick = { selected = index })
                        }
                    }
                }
            }
        }
        if (selected in book.instructions.indices) {
            val index = selected
            val note = book.instructions[index]
            val hasNext = index < book.instructions.lastIndex
            val next: () -> Unit = { if (hasNext) selected = index + 1 }
            AlertDialog(
                onDismissRequest = { selected = -1 },
                properties = DialogProperties(usePlatformDefaultWidth = false),
                modifier = Modifier.padding(horizontal = 12.dp),
                title = { Text("Instrukcja ${note.number} / ${book.instructions.size}") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(maneuverLabel(note), style = MaterialTheme.typography.titleLarge)
                        SurfaceNoticeText(note)
                        Text("Od startu: ${km(note.distanceKm)} km\nOd poprzedniej: ${km(note.distanceFromPreviousKm)} km")
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            val arrow = painterResource(R.drawable.ic_roadbook_next)
                            FilledTonalIconButton(onClick = { selected = index - 1 }, enabled = index > 0) {
                                Icon(arrow, "Poprzednia instrukcja", Modifier.rotate(180f))
                            }
                            val advance = if (hasNext) Modifier.clickable(
                                role = Role.Button, onClickLabel = "Następna instrukcja", onClick = next
                            ) else Modifier
                            JunctionDiagram(note, Modifier.weight(1f).height(180.dp).then(advance))
                            FilledTonalIconButton(onClick = next, enabled = hasNext) {
                                Icon(arrow, "Następna instrukcja")
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { selected = -1 }) { Text("Wróć do siatki") } }
            )
        }
    }
}

@Composable
private fun InstructionCell(note: RoadbookInstruction, onClick: () -> Unit) {
    OutlinedCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("#${note.number} · ${km(note.distanceKm)} km", style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold)
            JunctionDiagram(note, Modifier.fillMaxWidth().height(92.dp))
            Text(maneuverLabel(note), style = MaterialTheme.typography.labelMedium, minLines = 2, maxLines = 2)
            SurfaceNoticeText(note)
            Text("+ ${km(note.distanceFromPreviousKm)} km", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Vector-only rendering: no bitmaps or graph data kept by the reader. */
@Composable
private fun JunctionDiagram(note: RoadbookInstruction, modifier: Modifier = Modifier) {
    val routeColor = MaterialTheme.colorScheme.onSurface
    val branchColor = MaterialTheme.colorScheme.outline
    Box(modifier, contentAlignment = Alignment.Center) {
    Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Schemat: ${maneuverLabel(note)}" }) {
        val origin = Offset(size.width / 2, size.height / 2)
        val radius = minOf(size.width, size.height) * .38f
        val width = 3.dp.toPx()
        fun endpoint(degrees: Double, scale: Float = 1f): Offset {
            val angle = Math.toRadians(degrees)
            return origin + Offset(sin(angle).toFloat() * radius * scale, -cos(angle).toFloat() * radius * scale)
        }
        fun arrow(degrees: Double, scale: Float = 1f) {
            val end = endpoint(degrees, scale)
            val angle = Math.toRadians(degrees)
            val unit = Offset(sin(angle).toFloat(), -cos(angle).toFloat())
            val normal = Offset(-unit.y, unit.x)
            val length = 9.dp.toPx()
            drawLine(routeColor, end, end - unit * length + normal * (length * .45f), width, StrokeCap.Round)
            drawLine(routeColor, end, end - unit * length - normal * (length * .45f), width, StrokeCap.Round)
        }
        if (note.maneuver == RoadbookManeuver.ROUNDABOUT) {
            val ringRadius = radius * .43f
            drawCircle(routeColor, ringRadius, origin, style = Stroke(width))
            note.arms.forEach {
                drawLine(routeColor, endpoint(it.relativeBearing, .43f), endpoint(it.relativeBearing), width, StrokeCap.Round)
                if (it.isEntry) drawCircle(routeColor, 4.dp.toPx(), endpoint(it.relativeBearing))
                if (it.isExit) arrow(it.relativeBearing)
            }
        } else if (note.arms.isEmpty()) {
            drawLine(routeColor, endpoint(180.0), endpoint(0.0), width, StrokeCap.Round)
            drawCircle(routeColor, 4.dp.toPx(), endpoint(180.0))
            if (note.maneuver == RoadbookManeuver.FINISH) {
                drawCircle(routeColor, 6.dp.toPx(), endpoint(0.0))
            } else arrow(0.0)
        } else {
            // Draw context first, then the chosen passage to keep it legible at crossings.
            note.arms.filter { !it.isEntry && !it.isExit }.forEach {
                drawLine(branchColor, origin, endpoint(it.relativeBearing), 1.5.dp.toPx(), StrokeCap.Round)
            }
            note.arms.filter { it.isEntry || it.isExit }.forEach {
                drawLine(routeColor, origin, endpoint(it.relativeBearing), width, StrokeCap.Round)
                if (it.isEntry) drawCircle(routeColor, 4.dp.toPx(), endpoint(it.relativeBearing))
                if (it.isExit) arrow(it.relativeBearing, if (it.isEntry) .65f else 1f)
            }
        }
    }
    note.roundabout?.exitNumber?.let { Text(it.toString(), style = MaterialTheme.typography.labelLarge,
        color = routeColor, fontWeight = FontWeight.Bold) }
    }
}

private fun km(value: Double) = String.format(Locale.US, "%.2f", value)

private fun maneuverLabel(note: RoadbookInstruction): String {
    val text = when (note.maneuver) {
        RoadbookManeuver.START -> "Start"
        RoadbookManeuver.FINISH -> "Meta"
        RoadbookManeuver.STRAIGHT -> "Jedź prosto"
        RoadbookManeuver.LEFT -> "Skręć w lewo"
        RoadbookManeuver.RIGHT -> "Skręć w prawo"
        RoadbookManeuver.U_TURN -> "Zawróć"
        RoadbookManeuver.VIA -> "Punkt via"
        RoadbookManeuver.ROUNDABOUT -> when {
            note.roundabout?.endsInside == true -> "Jedź po rondzie"
            note.roundabout?.exitNumber != null -> "Rondo · ${note.roundabout.exitNumber}. zjazd"
            else -> "Zjedź z ronda"
        }
    }
    return if (note.viaNumbers.isEmpty()) text else "$text · Via ${note.viaNumbers.joinToString(", ")}"
}


@Composable
private fun SurfaceNoticeText(note: RoadbookInstruction) {
    val text = when (note.surfaceNotice) {
        SurfaceNotice.ENTER_UNPAVED -> "Wjazd na drogę nieutwardzoną"
        SurfaceNotice.START_UNPAVED -> "Start na drodze nieutwardzonej"
        SurfaceNotice.ROUNDABOUT_EXIT_UNPAVED -> "Zjazd na drogę nieutwardzoną"
        SurfaceNotice.ROUNDABOUT_UNPAVED -> "Odcinek nieutwardzony na rondzie"
        null -> return
    }
    Text(text, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary)
}
