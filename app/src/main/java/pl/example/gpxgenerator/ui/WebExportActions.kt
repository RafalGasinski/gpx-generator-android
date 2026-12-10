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
import pl.example.gpxgenerator.routing.WebGpxTarget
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
                model.statusMessage.value = when (request.tool.id) {
                    "gpx_studio" -> "Zapisano GPX. W gpx.studio wybierz Plik → Otwórz i wskaż zapisany plik."
                    "mapy_cz_web" -> "Zapisano GPX. Zaloguj się w Mapy.com i wybierz Narzędzia → Importuj GPX."
                    else -> "Zapisano GPX. W ${request.tool.displayName} wybierz import i wskaż zapisany plik."
                }
                if (request.tool == WebNavHelper.MAPY_WEB) WebNavHelper.openBrowser(app, request.tool.url)
                else WebNavHelper.openEditor(app, request.tool.url)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                model.isError.value = true
                model.statusMessage.value = if (saved) "GPX zapisany, ale nie udało się otworzyć przeglądarki: ${e.message}"
                    else "Nie udało się zapisać GPX: ${e.message}"
            } finally { model.isExportingWeb.value = false }
        }
    }

    fun export(tool: WebToolInfo) {
        model.cancelBrowserTransfer()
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
        Text("Edytory WWW", style = MaterialTheme.typography.titleSmall)
        val tools = WebNavHelper.WEB_TOOLS
        Button(onClick = {
            model.openWebGpx(WebGpxTarget.STUDIO, candidate) { url -> WebNavHelper.openEditor(app, url) }
        }, enabled = !model.isExportingWeb.value, modifier = Modifier.fillMaxWidth()) {
            Text("Otwórz ślad w gpx.studio")
        }
        Button(onClick = {
            model.openWebGpx(WebGpxTarget.MAPY, candidate) { url -> WebNavHelper.openBrowser(app, url) }
        }, enabled = !model.isExportingWeb.value, modifier = Modifier.fillMaxWidth()) {
            Text("Otwórz ślad w Mapy.com (test)")
        }
        Button(onClick = { export(WebNavHelper.MAPY_WEB) }, enabled = !model.isExportingWeb.value,
            modifier = Modifier.fillMaxWidth()) {
            Text("Zapisz GPX i otwórz Mapy.com")
        }
        Text("Zapisz plik w Pobranych. W Mapy.com wybierz Narzędzia → Importuj GPX i wskaż zapisany plik.",
            style = MaterialTheme.typography.bodySmall)
        Text("Ręczny import pliku", style = MaterialTheme.typography.titleSmall)
        Text("Wybierz serwis i zapisz GPX, np. w Pobranych. W gpx.studio wybierz Plik → Otwórz.",
            style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (tool in tools) {
                OutlinedButton(onClick = { export(tool) },enabled = !model.isExportingWeb.value) { Text(tool.displayName) }
            }
        }
        if (model.isExportingWeb.value) Text("Zapisywanie GPX...",style = MaterialTheme.typography.bodySmall)
    }
}
