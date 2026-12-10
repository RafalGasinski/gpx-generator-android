package pl.example.gpxgenerator.location

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Each endpoint owns its pending lookup and its list of choices. */
internal class AddressSearch {
    var results by mutableStateOf(emptyList<SearchResultAddress>())
        private set
    var manualSearchRunning by mutableStateOf(false)
        private set
    var emptyResultHint by mutableStateOf<String?>(null)
        private set
    private var job: Job? = null

    fun search(scope: CoroutineScope, text: String, suggestions: Boolean,
               localLookup: (suspend (String) -> List<SearchResultAddress>)? = null,
               lookup: suspend (String) -> List<SearchResultAddress>) {
        clear()
        val query = text.trim()
        if (query.isEmpty() || (suggestions && query.length < 3)) return
        manualSearchRunning = !suggestions
        job = scope.launch {
            if (suggestions) delay(500)
            val local = localLookup?.invoke(query).orEmpty()
            ensureActive()
            results = local
            val found = if (local.size >= PLACE_LIMIT) local else mergePlaceResults(local, lookup(query))
            ensureActive()
            results = found
            if (found.isEmpty()) {
                emptyResultHint = if (suggestions) "Brak podpowiedzi. Użyj przycisku „Szukaj”, aby wyszukać pełną nazwę."
                    else "Nie znaleziono miejsca. Dopisz ulicę lub miejscowość."
            }
            manualSearchRunning = false
        }
    }

    fun clear() {
        job?.cancel()
        job = null
        results = emptyList()
        manualSearchRunning = false
        emptyResultHint = null
    }
}
