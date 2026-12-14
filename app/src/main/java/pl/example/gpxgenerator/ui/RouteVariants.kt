package pl.example.gpxgenerator.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import pl.example.gpxgenerator.GeneratorViewModel
import pl.example.gpxgenerator.generator.RouteCandidate
import pl.example.gpxgenerator.generator.RouteCandidateGenerator
import pl.example.gpxgenerator.generator.canFindAlternatives

internal fun variantColor(index: Int, dark: Boolean): Int = when (index) {
    1 -> if (dark) 0xFFFFB45C.toInt() else 0xFFC64A00.toInt()
    2 -> if (dark) 0xFFD8A3FF.toInt() else 0xFF8626BA.toInt()
    else -> if (dark) 0xFF60A5FA.toInt() else 0xFF2563EB.toInt()
}

@Composable
internal fun RouteVariants(active: RouteCandidate, model: GeneratorViewModel) {
    val variants = model.variants.value
    if (model.isLoading.value) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(model.liveProgressText.value, style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = model::cancelAlternatives, modifier = Modifier.fillMaxWidth()) {
            Text("Anuluj szukanie alternatyw")
        }
    } else if (variants.size > 1) {
        VariantComparison(active, variants, model.isExportingWeb.value, model::selectVariant)
    } else if (variants.isEmpty() && active.canFindAlternatives) {
        val app = LocalContext.current.applicationContext
        OutlinedButton(onClick = {
            model.findAlternatives { route, progress -> RouteCandidateGenerator.findAlternatives(app, route, progress) }
        }, modifier = Modifier.fillMaxWidth(), enabled = !model.isImportingMap.value &&
            !model.isClearingCache.value && !model.isExportingWeb.value) {
            Text("Znajdź alternatywy")
        }
    } else if (active.resourceWarning != null || active.stages.isNotEmpty()) {
        Text(if (active.stages.isNotEmpty()) "Alternatywy są niedostępne w trybie etapowym."
            else "Alternatywy są niedostępne ze względu na zużycie pamięci.",
            style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun VariantComparison(active: RouteCandidate, variants: List<RouteCandidate>, busy: Boolean, select: (Int) -> Unit) {
    val tracks = remember(variants) { variants.map { it.roadPoints } }
    val dark = LocalAppDarkTheme.current
    OsmMapView(startPoint = active.start, endPoint = active.end.takeUnless { active.loopTargetKm != null },
        routePoints = active.roadPoints, comparisonTracks = tracks,
        viaPoints = active.viaPoints.mapIndexed { i, point -> ViaMapPoint(i.toLong(), i + 1, point) },
        selectionMode = MapSelectionMode.VIEW_ONLY, onPointSelected = {},
        modifier = Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(12.dp)))
    Column(Modifier.fillMaxWidth().selectableGroup()) {
        variants.forEachIndexed { index, route ->
            val selected = active === route
            val color = Color(variantColor(index, dark))
            val delta = route.estimatedDistanceKm - variants.first().estimatedDistanceKm
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                .background(if (selected) color.copy(alpha = 0.12f) else Color.Transparent)
                .selectable(selected, enabled = !busy, role = Role.RadioButton, onClick = { select(index) })
                .heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                RadioButton(selected, onClick = null, colors = RadioButtonDefaults.colors(
                    selectedColor = color, unselectedColor = color))
                Text("${'A' + index} · %.1f km".format(route.estimatedDistanceKm),
                    style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(if (index == 0) "Pierwotna" else "%+.1f km".format(delta),
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    active.loopTargetKm?.let { target ->
        Text("Cel %.1f km · odchylenie %+.0f%% · powtarzane odcinki %.0f%%".format(target,
            (active.estimatedDistanceKm / target - 1) * 100, (active.loopRepeatedFraction ?: 0.0) * 100),
            style = MaterialTheme.typography.bodySmall)
    }
}
