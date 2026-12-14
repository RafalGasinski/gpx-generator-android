package pl.example.gpxgenerator.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import pl.example.gpxgenerator.GeneratorViewModel
import pl.example.gpxgenerator.RouteResourceChoice

@Composable
internal fun RouteResourceDialogs(model: GeneratorViewModel) {
    model.resourceConfirmation.value?.let { request ->
        AlertDialog(
            onDismissRequest = { request.response.complete(RouteResourceChoice.CANCEL) },
            title = { Text("Trasa mocno obciąży telefon") },
            text = {
                Text("Wyznaczenie tego obszaru może wykorzystać większość pamięci aplikacji i zakończyć się jej brakiem. " +
                    "Zalecane są mniejsze etapy. Dla tego obszaru dostępne jest generowanie samego GPX, bez roadbooka.")
            },
            confirmButton = {
                TextButton(onClick = {
                    if (request.roadbookRequested) model.generateRoadbook.value = false
                    request.response.complete(RouteResourceChoice.GENERATE_GPX)
                }) { Text("Wyznacz GPX mimo ryzyka") }
            },
            dismissButton = {
                TextButton(onClick = {
                    request.response.complete(if (model.loopMode.value) RouteResourceChoice.CANCEL else RouteResourceChoice.STAGES)
                }) { Text(if (model.loopMode.value) "Zmień pętlę" else "Podziel na etapy") }
            }
        )
    }
    model.resourceLimit.value?.let { error ->
        AlertDialog(
            onDismissRequest = { model.resourceLimit.value = null },
            title = { Text(if (model.loopMode.value) "Zmniejsz obszar pętli" else "Wymagany podział trasy") },
            text = {
                Text(when {
                    model.loopMode.value -> "Ten obszar przekracza limit danych dla dostępnej pamięci. Skróć pętlę lub wybierz trasę z punktami via."
                    error.stageLabel != null -> "${error.stageLabel} nadal przekracza limit danych. Dodaj kolejny punkt via albo zmień punkty, aby zmniejszyć ten etap."
                    else -> "Ten obszar przekracza limit danych dla dostępnej pamięci. Wybierz automatyczny podział. Możesz też wskazać własne via."
                })
            },
            confirmButton = {
                TextButton(onClick = { model.useStagedRouting() }) {
                    Text(if (model.loopMode.value) "Zmień pętlę" else "Ustaw podział automatyczny")
                }
            },
            dismissButton = {
                TextButton(onClick = { model.resourceLimit.value = null }) { Text("Wróć") }
            }
        )
    }
}
