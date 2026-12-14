package pl.example.gpxgenerator.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import pl.example.gpxgenerator.GeneratorTab
import pl.example.gpxgenerator.GeneratorViewModel

/** Shown at the screen root, also for map-source actions on the Maps tab. */
@Composable
internal fun RouteChangeDialog(model: GeneratorViewModel) {
    val pending = model.pendingRouteChange.value ?: return
    AlertDialog(
        onDismissRequest = model::cancelRouteChange,
        title = { Text("Usunąć bieżący wynik?") },
        text = {
            val what = if (model.variants.value.size > 1) "wszystkie warianty trasy"
                else if (pending.candidate.roadbook != null) "bieżącą trasę i jej roadbook" else "bieżącą trasę"
            val hint = if (pending.candidate.savedGpx == null) "Możesz wcześniej zapisać wynik w zakładce „${GeneratorTab.ROUTE.label}”. "
                else ""
            Text("${pending.message} usunie $what z podglądu. ${hint}Kontynuować?")
        },
        confirmButton = { TextButton(enabled = !model.isLoading.value, onClick = model::confirmRouteChange) { Text("Kontynuuj") } },
        dismissButton = { TextButton(onClick = model::cancelRouteChange) { Text("Zachowaj trasę") } }
    )
}
