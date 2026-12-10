package pl.example.gpxgenerator.location

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.model.GeoPoint

class AddressSearchTest {
    private val wadowice = SearchResultAddress("Wadowice", GeoPoint(49.88, 19.49))
    private val skawina = SearchResultAddress("Skawina", GeoPoint(49.97, 19.83))

    @Test(timeout = 5000) fun rapidEditsLookUpOnlyTheLatestEligibleText() = runBlocking {
        val search = AddressSearch()
        val queries = mutableListOf<String>()
        val finished = CompletableDeferred<Unit>()
        val lookup: suspend (String) -> List<SearchResultAddress> = {
            queries.add(it)
            finished.complete(Unit)
            listOf(wadowice)
        }
        search.search(this, "  Wa ", true, lookup = lookup)
        search.search(this, "Wad", true, lookup = lookup)
        yield()
        search.search(this, " Wado ", true, lookup = lookup)
        yield()
        assertTrue(queries.isEmpty())
        finished.await()
        assertEquals(listOf("Wado"), queries)
        assertEquals(listOf(wadowice), search.results)
    }

    @Test(timeout = 5000) fun lateResultCannotReplaceNewerChoices() = runBlocking {
        val search = AddressSearch()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val oldLookupReturned = CompletableDeferred<Unit>()
        search.search(this, "Wado", true) {
            withContext(NonCancellable) {
                started.complete(Unit)
                release.await()
                oldLookupReturned.complete(Unit)
                listOf(wadowice)
            }
        }
        started.await()
        search.search(this, "Skawina", false) { listOf(skawina) }
        yield()
        release.complete(Unit)
        oldLookupReturned.await()
        yield()
        assertEquals(listOf(skawina), search.results)
    }

    @Test(timeout = 5000) fun localChoicesAreVisibleWhileAProviderIsPending() = runBlocking {
        val search = AddressSearch()
        val local = listOf(skawina, SearchResultAddress("Skawica", GeoPoint(49.68, 19.62)))
        val providerStarted = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        search.search(this, "Skaw", true, localLookup = { local }) {
            providerStarted.complete(Unit)
            finish.await()
            listOf(skawina)
        }
        providerStarted.await()
        assertEquals(local, search.results)
        finish.complete(Unit)
        yield()
        assertEquals(local, search.results)
    }

    @Test(timeout = 5000) fun fullLocalListNeedsNoProvider() = runBlocking {
        val search = AddressSearch()
        val local = (1..5).map { SearchResultAddress("Nowa Wieś $it", GeoPoint(50.0 + it, 20.0)) }
        val loaded = CompletableDeferred<Unit>()
        search.search(this, "Nowa", true, localLookup = { loaded.complete(Unit); local }) {
            error("A full local list should work offline")
        }
        loaded.await()
        assertEquals(local, search.results)
    }

    @Test(timeout = 5000) fun manualSearchAllowsShortNamesAndEditingClearsOldResults() = runBlocking {
        val search = AddressSearch()
        search.search(this, "Os", false) { listOf(wadowice) }
        yield()
        assertEquals(listOf(wadowice), search.results)
        search.search(this, " O ", true) { error("Too short for suggestions") }
        yield()
        assertTrue(search.results.isEmpty())
        assertNull(search.emptyResultHint)
        search.search(this, "Os", false) { emptyList() }
        yield()
        assertNotNull(search.emptyResultHint)
        assertFalse(search.manualSearchRunning)
    }
}
