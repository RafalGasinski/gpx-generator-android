package pl.example.gpxgenerator.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.example.gpxgenerator.GeneratorViewModel
import pl.example.gpxgenerator.generator.RouteCandidate
import pl.example.gpxgenerator.gpx.GpxExporter
import pl.example.gpxgenerator.routing.WebExportRequest
import pl.example.gpxgenerator.routing.WebNavHelper
import pl.example.gpxgenerator.routing.WebToolInfo

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WebExportActions(candidate: RouteCandidate, model: GeneratorViewModel) {
    val app = LocalContext.current.applicationContext
    val scope = model.taskScope
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/gpx+xml")) { uri ->
        val request = model.pendingWebExport
        model.pendingWebExport = null
        if (uri == null) {
            model.isExportingWeb.value = false
        } else if (request == null) {
            model.isExportingWeb.value = false
            model.isError.value = true
            model.statusMessage.value = "Brak trasy do zapisania. Ponów eksport GPX."
        } else scope.launch {
            var saved = false
            try {
                withContext(Dispatchers.IO) { GpxExporter.writeGpxDocument(app,request.candidate,uri) }
                saved = true
                model.isError.value = false
                model.statusMessage.value = "Zapisano GPX w wybranym miejscu. W ${request.tool.displayName} wybierz import pliku GPX. " +
                    if (request.tool.id == "gpx_studio") "W edytorze: Plik / File → Otwórz / Open… i wskaż zapisany plik." else "Wskaż zapisany plik."
                WebNavHelper.openEditor(app,request.tool)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                model.isError.value = true
                model.statusMessage.value = if (saved) "GPX zapisany, ale nie udało się otworzyć przeglądarki: ${e.message}"
                    else "Nie udało się zapisać GPX: ${e.message}"
            } finally { model.isExportingWeb.value = false }
        }
    }

    fun export(tool: WebToolInfo) {
        model.pendingWebExport = WebExportRequest(tool,candidate)
        model.isExportingWeb.value = true
        try { save.launch("trasa_motocyklowa.gpx") }
        catch (e: Exception) {
            model.pendingWebExport = null
            model.isExportingWeb.value = false
            model.isError.value = true
            model.statusMessage.value = "Nie udało się otworzyć zapisu pliku: ${e.message}"
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Edytory WWW — zapis i ręczny import", style = MaterialTheme.typography.titleSmall)
        Text("Wybierz miejsce zapisu GPX, np. Pobrane. Następnie w otwartym serwisie zaimportuj ten plik. " +
            "W gpx.studio: Plik / File → Otwórz / Open…",
            style = MaterialTheme.typography.bodySmall)
        val tools = WebNavHelper.WEB_TOOLS
        val primary = tools.first { it.isPrimary }
        Button(onClick = { export(primary) },enabled = !model.isExportingWeb.value,
            modifier = Modifier.fillMaxWidth()) { Text("Zapisz GPX i otwórz ${primary.displayName}") }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (tool in tools.filterNot { it.isPrimary }) {
                OutlinedButton(onClick = { export(tool) },enabled = !model.isExportingWeb.value) { Text(tool.displayName) }
            }
        }
        if (model.isExportingWeb.value) Text("Zapisywanie GPX...",style = MaterialTheme.typography.bodySmall)
    }
}
