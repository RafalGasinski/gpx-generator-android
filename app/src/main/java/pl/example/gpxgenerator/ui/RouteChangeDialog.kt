package pl.example.gpxgenerator.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import pl.example.gpxgenerator.GeneratorViewModel

/** Shown at the screen root, also for map-source actions on the Maps tab. */
@Composable
internal fun RouteChangeDialog(model: GeneratorViewModel) {
    val pending = model.pendingRouteChange.value ?: return
    AlertDialog(
        onDismissRequest = model::cancelRouteChange,
        title = { Text("Usunąć bieżący wynik?") },
        text = { Text("${pending.message} usunie wygenerowaną trasę z podglądu wraz z roadbookiem, jeśli został utworzony. " +
            "Możesz ją wcześniej zapisać jako GPX. Kontynuować?") },
        confirmButton = { TextButton(enabled = !model.isLoading.value, onClick = model::confirmRouteChange) { Text("Kontynuuj") } },
        dismissButton = { TextButton(onClick = model::cancelRouteChange) { Text("Zachowaj trasę") } }
    )
}
