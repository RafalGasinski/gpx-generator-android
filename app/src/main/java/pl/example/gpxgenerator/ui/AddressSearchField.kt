package pl.example.gpxgenerator.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import pl.example.gpxgenerator.location.AddressSearch
import pl.example.gpxgenerator.location.GeocoderHelper
import pl.example.gpxgenerator.location.SearchResultAddress

@Composable
internal fun AddressSearchField(label: String, query: String, enabled: Boolean, search: AddressSearch,
                               scope: CoroutineScope, onEdit: (String) -> Unit, onSelect: (SearchResultAddress) -> Unit,
                               onSubmit: (() -> Boolean)? = null,
                               requestChange: (() -> Unit) -> Unit = { it() }) {
    val app = LocalContext.current.applicationContext
    val uriHandler = LocalUriHandler.current
    val focus = LocalFocusManager.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = query,
            onValueChange = { text ->
                requestChange {
                    onEdit(text)
                    search.search(scope, text, suggestions = true,
                        localLookup = { GeocoderHelper.findSettlements(app, it) }) { GeocoderHelper.findWithAndroid(app, it) }
                }
            },
            label = { Text(label) }, singleLine = true, enabled = enabled, modifier = Modifier.weight(1f)
        )
        Button(
            enabled = enabled && query.isNotBlank() && !search.manualSearchRunning,
            onClick = {
                if (onSubmit?.invoke() != true) {
                    search.search(scope, query, suggestions = false) { GeocoderHelper.findAddress(app, it) }
                }
            }
        ) { Text(if (search.manualSearchRunning) "Szukam…" else "Szukaj") }
    }
    if (search.results.isNotEmpty()) {
        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.small) {
            Column {
                search.results.forEach { result ->
                    Text(result.displayName, style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.fillMaxWidth().clickable(enabled = enabled) {
                            requestChange {
                                search.clear()
                                onSelect(result)
                                focus.clearFocus()
                            }
                        }.padding(12.dp))
                }
                Text("Indeks miejscowości © OpenStreetMap contributors · ODbL",
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.clickable { uriHandler.openUri("https://www.openstreetmap.org/copyright") }
                        .padding(8.dp))
            }
        }
    }
    search.emptyResultHint?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
}
