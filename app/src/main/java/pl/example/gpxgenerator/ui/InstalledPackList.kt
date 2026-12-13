package pl.example.gpxgenerator.ui

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.example.gpxgenerator.location.SettlementIndex
import pl.example.gpxgenerator.offline.packs.*

private fun Context.packRegionPrefs() = getSharedPreferences("installed_map_regions", Context.MODE_PRIVATE)

internal fun saveCatalogRegions(context: Context, catalog: RoadPackCatalog) {
    val edit = context.packRegionPrefs().edit()
    for ((id, regions) in catalog.regionNamesByPack()) edit.putStringSet(id, regions.toSet())
    edit.putStringSet("catalog-region-names", catalog.regions.map { it.name }.toSet())
    for (region in catalog.regions) edit.putStringSet("region:${region.name}", region.packIds.toSet())
    edit.apply()
}

@Composable
internal fun InstalledPackList(installed: List<RoadPackInfo>, catalog: RoadPackCatalog?, busy: Boolean,
                              onRemove: (RoadPackInfo) -> Unit) {
    val app = LocalContext.current.applicationContext
    var groups by remember(installed, catalog) { mutableStateOf<Map<String, List<InstalledPackArea>>?>(null) }
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(installed, catalog) {
        groups = withContext(Dispatchers.IO) {
            val index = SettlementIndex.open(app)
            val regions = index?.bundledPackRegions().orEmpty().toMutableMap()
            val prefs = app.packRegionPrefs()
            for (pack in installed) {
                val id = pack.catalogId
                prefs.getStringSet(id, null)?.let { regions[id] = it.toList() }
            }
            catalog?.let { regions.putAll(it.regionNamesByPack()) }
            val cachedSelections = prefs.getStringSet("catalog-region-names", null)?.associateWith {
                prefs.getStringSet("region:$it", emptySet()).orEmpty()
            }
            val complete = catalog?.completeRegionNames(installed)
                ?: cachedSelections?.let { completeRegionNames(it, installed) }
            installedPackAreas(installed, regions, index?.townsForMapLabels().orEmpty(),
                index?.packDisplayRegions().orEmpty(), complete)
        }
    }
    val sections = groups
    if (sections == null) {
        Text("Odczytywanie regionów…", style = MaterialTheme.typography.bodySmall)
        return
    }
    if (catalog != null) Text("Pliki wspólne i marginesy są przypisane do kompletnych regionów. " +
        "Dane spoza tych regionów znajdziesz w pozostałych mapach.", style = MaterialTheme.typography.bodySmall)
    for ((region, rows) in sections) {
        val open = expanded == region
        OutlinedButton(onClick = { expanded = if (open) null else region }, modifier = Modifier.fillMaxWidth()) {
            Text(region, Modifier.weight(1f), textAlign = TextAlign.Start)
            Text("${rows.size}  ${if (open) "▴" else "▾"}")
        }
        if (!open) continue
        val labels = remember(rows) { rows.groupingBy { it.label }.eachCount() }
        for (row in rows) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(row.label, style = MaterialTheme.typography.bodyMedium)
                    Text("%.1f MB".format(row.pack.sizeBytes / 1_000_000.0), style = MaterialTheme.typography.bodySmall)
                    if (labels.getValue(row.label) > 1) {
                        Text(if (row.label == row.pack.name) row.pack.file.name else row.pack.name,
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
                TextButton(enabled = !busy, onClick = { onRemove(row.pack) }) { Text("Usuń z telefonu") }
            }
        }
    }
}
