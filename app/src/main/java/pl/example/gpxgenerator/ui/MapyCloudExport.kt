package pl.example.gpxgenerator.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.example.gpxgenerator.BuildConfig
import pl.example.gpxgenerator.GeneratorViewModel
import pl.example.gpxgenerator.generator.RouteCandidate
import pl.example.gpxgenerator.routing.GpxTransferConnection
import pl.example.gpxgenerator.routing.GpxTransferSettings
import pl.example.gpxgenerator.routing.WebNavHelper

/** Cloud upload is explicit and independent of local routing and the gpx.studio transfer. */
@Composable
internal fun MapyCloudExport(candidate: RouteCandidate, model: GeneratorViewModel) {
    val app = LocalContext.current.applicationContext
    var connection by remember { mutableStateOf<GpxTransferConnection?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var configure by remember { mutableStateOf(false) }
    var confirm by remember(candidate) { mutableStateOf(false) }
    var endpoint by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(app) {
        connection = withContext(Dispatchers.IO) { GpxTransferSettings.read(app) }
        loaded = true
    }
    Button(enabled = loaded && !model.isExportingWeb.value,
        modifier = Modifier.fillMaxWidth(), onClick = {
            if (connection == null) {
                if (BuildConfig.DEBUG) { error = null; configure = true }
                else {
                    model.isError.value = true
                    model.statusMessage.value = "Usługa przekazywania GPX nie jest jeszcze skonfigurowana. Użyj ręcznego importu."
                }
            } else confirm = true
        }) { Text("Otwórz ślad w Mapy.com (test)") }
    if (model.uploadedGpx.value != null) TextButton(
        enabled = !model.isExportingWeb.value, onClick = { model.removeUploadedGpx() }
    ) { Text("Usuń ostatni GPX ze schowka") }
    if (BuildConfig.DEBUG) TextButton(enabled = loaded && !model.isExportingWeb.value, onClick = {
        endpoint = connection?.endpoint.orEmpty()
        token = connection?.uploadToken.orEmpty()
        error = null
        configure = true
    }) { Text("Połączenie z usługą GPX (test)") }

    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text("Przekazać GPX do Mapy.com?") },
        text = { Text("Ślad trafi do tymczasowego schowka w Cloudflare, skąd pobierze go Mapy.com. " +
            "Link wygaśnie po około 10 minutach, a plik zostanie automatycznie usunięty. W Mapy.com wymagane jest zalogowanie.") },
        confirmButton = { TextButton(onClick = {
            confirm = false
            connection?.let { model.openMapyViaCloud(candidate, it) { url -> WebNavHelper.openBrowser(app, url) } }
        }) { Text("Przekaż GPX") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Anuluj") } })

    if (configure && BuildConfig.DEBUG) AlertDialog(onDismissRequest = { configure = false; token = "" },
        title = { Text("Testowe połączenie GPX") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Podaj adres wdrożonej usługi i wygasający kod dostępu testera. Nie wpisuj kluczy R2 ani sekretu podpisującego.")
            OutlinedTextField(value = endpoint, onValueChange = { endpoint = it }, singleLine = true,
                label = { Text("Adres HTTPS usługi") })
            OutlinedTextField(value = token, onValueChange = { token = it }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), label = { Text("Kod dostępu testera") })
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        } },
        confirmButton = { TextButton(enabled = !model.isExportingWeb.value, onClick = {
            val chosen = GpxTransferConnection(endpoint.trim(), token.trim())
            model.taskScope.launch {
                try {
                    withContext(Dispatchers.IO) { GpxTransferSettings.save(app, chosen) }
                    connection = chosen
                    configure = false
                    token = ""
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    error = e.message ?: "Nie udało się zapisać połączenia."
                }
            }
        }) { Text("Zapisz") } },
        dismissButton = { Row {
            if (connection != null) TextButton(onClick = {
                model.taskScope.launch {
                    try {
                        withContext(Dispatchers.IO) { GpxTransferSettings.clear(app) }
                        connection = null; token = ""; configure = false
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        error = e.message
                    }
                }
            }) { Text("Rozłącz") }
            TextButton(onClick = { configure = false; token = "" }) { Text("Anuluj") }
        } })
}
