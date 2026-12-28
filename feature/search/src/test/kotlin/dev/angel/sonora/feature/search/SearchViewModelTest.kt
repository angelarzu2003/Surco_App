package dev.angel.sonora.feature.search

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import dev.angel.sonora.core.domain.model.OnlineSearchResults
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.OnlineAlbum
import dev.angel.sonora.core.domain.streaming.OnlineArtist
import dev.angel.sonora.core.domain.streaming.OnlineCatalog
import dev.angel.sonora.core.testing.FakeAudioPreloader
import dev.angel.sonora.core.testing.FakeLibraryRepository
import dev.angel.sonora.core.testing.FakeOnlineBrowser
import dev.angel.sonora.core.testing.FakeOnlineCatalog
import dev.angel.sonora.core.testing.FakeSearchHistory
import dev.angel.sonora.core.testing.MainDispatcherRule
import dev.angel.sonora.core.testing.testTrack
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {

    @get:Rule
    val main = MainDispatcherRule(StandardTestDispatcher())

    private val catalog = FakeOnlineCatalog().apply {
        sources.value = setOf(TrackSource.AUDIUS, TrackSource.JAMENDO)
        results[TrackSource.AUDIUS] = listOf(RemoteTrack(TrackSource.AUDIUS, "a1", "Luz en línea", "Faros", durationMs = 180_000))
    }

    private val history = FakeSearchHistory()

    private val library = FakeLibraryRepository().apply {
        tracks.value = listOf(testTrack(1, title = "Luz de neón"), testTrack(2, title = "Marea alta"))
    }

    @Test
    fun `typing quickly searches only once with the final text`() = runTest(main.dispatcher) {
        val viewModel = SearchViewModel(SavedStateHandle(), library, catalog, FakeOnlineBrowser(), history, FakeAudioPreloader())
        viewModel.results.test {
            viewModel.onQueryChange("l")
            viewModel.onQueryChange("lu")
            viewModel.onQueryChange("luz")

            var results = awaitItem()
            while (results.query != "luz") results = awaitItem()
            assertEquals(listOf("Luz de neón"), results.tracks.map { it.title })
            assertFalse("l" in library.searchQueries || "lu" in library.searchQueries)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `query and filter survive process death`() {
        val handle = SavedStateHandle()
        SearchViewModel(handle, library, catalog, FakeOnlineBrowser(), history, FakeAudioPreloader()).apply {
            onQueryChange("marea")
            onFilterChange(SearchFilter.ALBUMS)
        }
        val restored = SearchViewModel(handle, library, catalog, FakeOnlineBrowser(), history, FakeAudioPreloader())
        assertEquals("marea", restored.query.value)
        assertEquals(SearchFilter.ALBUMS, restored.filter.value)
    }

    @Test
    fun `a huge pasted text is cut instead of being searched whole`() = runTest {
        val viewModel = SearchViewModel(SavedStateHandle(), library, catalog, FakeOnlineBrowser(), history, FakeAudioPreloader())
        viewModel.onQueryChange("la ".repeat(100_000))
        assertEquals(300, viewModel.query.value.length)
    }

    @Test
    fun `online search waits longer, groups by source and reports sources that failed`() = runTest(main.dispatcher) {
        catalog.failing = setOf(TrackSource.JAMENDO)
        val viewModel = SearchViewModel(SavedStateHandle(), library, catalog, FakeOnlineBrowser(), history, FakeAudioPreloader())
        viewModel.online.test {
            viewModel.onQueryChange("l")
            viewModel.onQueryChange("luz")
            var state = awaitItem()
            while (state.query != "luz" || state.loading) state = awaitItem()
            assertEquals(listOf("luz"), catalog.searches)
            assertEquals(listOf("Luz en línea"), state.results.bySource[TrackSource.AUDIUS]?.map { it.title })
            assertEquals(setOf(TrackSource.JAMENDO), state.results.failed)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `one letter does not hit the online catalogs`() = runTest(main.dispatcher) {
        val viewModel = SearchViewModel(SavedStateHandle(), library, catalog, FakeOnlineBrowser(), history, FakeAudioPreloader())
        viewModel.online.test {
            viewModel.onQueryChange("l")
            var state = awaitItem()
            while (state.query != "l") state = awaitItem()
            assertFalse(state.loading)
            assertEquals(emptyList<String>(), catalog.searches)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `suggestions start with past searches and then add the catalog ones without repeats`() = runTest(main.dispatcher) {
        history.current.value = listOf("luz de neón faros", "marea alta", "Luz")
        catalog.suggested = listOf("luz de neón faros", "luz verde", "luz")
        val viewModel = SearchViewModel(SavedStateHandle(), library, catalog, FakeOnlineBrowser(), history, FakeAudioPreloader())
        val recent = backgroundScope.launch { viewModel.recent.collect {} }
        viewModel.suggestions.test {
            viewModel.onQueryChange("luz")
            var list = awaitItem()
            while (list.size < 2) list = awaitItem()
            assertEquals(listOf("luz de neón faros", "luz verde"), list)
            cancelAndIgnoreRemainingEvents()
        }
        recent.cancel()
    }

    @Test
    fun `a spelling mistake is searched again as YouTube Music writes it, and remembered well written`() = runTest(main.dispatcher) {
        catalog.suggested = listOf("marea alta", "marea alta en vivo")
        val viewModel = SearchViewModel(SavedStateHandle(), library, catalog, FakeOnlineBrowser(), history, FakeAudioPreloader())
        val mine = backgroundScope.launch { viewModel.results.collect {} }
        viewModel.online.test {
            viewModel.onQueryChange("mraea alta")
            var state = awaitItem()
            while (state.searched != "marea alta" || state.loading) state = awaitItem()
            assertEquals("lo escrito no se cambia", "mraea alta", state.query)
            assertEquals("marea alta", catalog.searches.last())
            assertEquals("marea alta", viewModel.results.value.similarTo)
            assertEquals(listOf("Marea alta"), viewModel.results.value.tracks.map { it.title })

            viewModel.remember()
            advanceUntilIdle()
            assertEquals(listOf("marea alta"), history.current.value)

            viewModel.searchAsTyped()
            while (state.searched != "mraea alta" || state.loading) state = awaitItem()
            assertEquals("mraea alta", catalog.searches.last())
            cancelAndIgnoreRemainingEvents()
        }
        mine.cancel()
    }

    @Test
    fun `when YouTube Music suggests nothing the words of the library correct it`() = runTest(main.dispatcher) {
        library.spelled = mapOf("mareea alta" to "marea alta")
        val viewModel = SearchViewModel(SavedStateHandle(), library, catalog, FakeOnlineBrowser(), history, FakeAudioPreloader())
        viewModel.online.test {
            viewModel.onQueryChange("mareea alta")
            var state = awaitItem()
            while (state.searched != "marea alta" || state.loading) state = awaitItem()
            assertEquals("marea alta", catalog.searches.last())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `confirming or using a suggestion remembers the search`() = runTest(main.dispatcher) {
        val viewModel = SearchViewModel(SavedStateHandle(), library, catalog, FakeOnlineBrowser(), history, FakeAudioPreloader())
        viewModel.onQueryChange("faros")
        viewModel.remember()
        viewModel.useSuggestion("marea alta")
        advanceUntilIdle()
        assertEquals("marea alta", viewModel.query.value)
        assertEquals(listOf("marea alta", "faros"), history.current.value)
        viewModel.forget("faros")
        advanceUntilIdle()
        assertEquals(listOf("marea alta"), history.current.value)
    }

    @Test
    fun `short audio and previews are left out of the results`() = runTest(main.dispatcher) {
        library.tracks.value = listOf(testTrack(1, title = "Luz de neón"), testTrack(3, title = "Luz nota de voz", durationMs = 8_000))
        catalog.results[TrackSource.AUDIUS] = listOf(
            RemoteTrack(TrackSource.AUDIUS, "a1", "Luz en línea", "Faros", durationMs = 180_000),
            RemoteTrack(TrackSource.AUDIUS, "a2", "Luz (Preview)", "Faros", durationMs = 180_000),
        )
        val viewModel = SearchViewModel(SavedStateHandle(), library, catalog, FakeOnlineBrowser(), history, FakeAudioPreloader())
        viewModel.online.test {
            viewModel.onQueryChange("luz")
            var state = awaitItem()
            while (state.query != "luz" || state.loading) state = awaitItem()
            assertEquals(listOf("Luz en línea"), state.results.bySource[TrackSource.AUDIUS]?.map { it.title })
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(listOf("Luz de neón"), awaitLocal(viewModel))
    }

    private suspend fun awaitLocal(viewModel: SearchViewModel): List<String> {
        var titles = emptyList<String>()
        viewModel.results.test {
            var results = awaitItem()
            while (results.query != "luz") results = awaitItem()
            titles = results.tracks.map { it.title }
            cancelAndIgnoreRemainingEvents()
        }
        return titles
    }

    /** Una fuente de canciones que no contesta tarda hasta 15 s en rendirse: los artistas no la esperan. */
    @Test
    fun `albums and artists do not wait for the slowest song source`() = runTest(main.dispatcher) {
        val slow = object : OnlineCatalog by catalog {
            override fun searchProgressive(query: String) = flow<OnlineSearchResults> { awaitCancellation() }
        }
        val browser = FakeOnlineBrowser().apply { artists = listOf(OnlineArtist("https://www.youtube.com/channel/UC1", "Joji")) }
        val viewModel = SearchViewModel(SavedStateHandle(), library, slow, browser, history, FakeAudioPreloader())
        viewModel.online.test {
            viewModel.onQueryChange("joji")
            var state = awaitItem()
            while (state.query != "joji" || state.browserLoading) state = awaitItem()
            assertEquals(listOf("Joji"), state.artists.map { it.name })
            assertEquals("las canciones siguen cargando", true, state.loading)
            cancelAndIgnoreRemainingEvents()
        }
    }

    /** Cada pregunta de más acerca el "Sorry…" con que YouTube Music deja de contestar. */
    @Test
    fun `pausing while typing asks for the songs, and albums and artists only once the text stays`() = runTest(main.dispatcher) {
        val browser = FakeOnlineBrowser()
        val viewModel = SearchViewModel(SavedStateHandle(), library, catalog, browser, history, FakeAudioPreloader())
        val collector = launch { viewModel.online.collect {} }
        viewModel.onQueryChange("luz")
        advanceTimeBy(500)
        viewModel.onQueryChange("luz en")
        advanceUntilIdle()
        assertEquals(listOf("luz", "luz en"), catalog.searches)
        assertEquals(listOf("luz en", "luz en"), browser.searches)
        assertFalse(viewModel.online.value.loading)
        collector.cancel()
    }

    /** Al volver de un álbum la lista no se vacía ni dice "cargando": así sigue por donde iba. */
    @Test
    fun `coming back to the search keeps what was found on screen`() = runTest(main.dispatcher) {
        val browser = FakeOnlineBrowser().apply { artists = listOf(OnlineArtist("https://www.youtube.com/channel/UC1", "Joji")) }
        val viewModel = SearchViewModel(SavedStateHandle(), library, catalog, browser, history, FakeAudioPreloader())
        viewModel.onQueryChange("luz")
        val first = launch { viewModel.online.collect {} }
        advanceUntilIdle()
        val found = viewModel.online.value
        assertEquals(listOf("Joji"), found.artists.map { it.name })
        first.cancel()
        advanceTimeBy(60_000)

        val seen = mutableListOf<OnlineState>()
        val back = launch { viewModel.online.collect { seen += it } }
        advanceUntilIdle()
        assertEquals(listOf(found), seen)

        // Lo que haya cambiado mientras tanto entra ya listo.
        browser.artists = emptyList()
        back.cancel()
        advanceTimeBy(60_000)
        seen.clear()
        val again = launch { viewModel.online.collect { seen += it } }
        advanceUntilIdle()
        assertEquals(listOf(found, found.copy(artists = emptyList())), seen)
        again.cancel()
    }

    /** "Sin resultados" solo si internet contestó: sin red o con YouTube caído es otra cosa. */
    @Test
    fun `nothing found is not the same as nobody answered`() {
        val nothing = OnlineSearchResults("luz", mapOf(TrackSource.YOUTUBE to emptyList()))
        assertEquals(true, OnlineState("luz", results = nothing).isEmpty)
        assertEquals(false, OnlineState("luz", results = nothing, browserFailed = true).isEmpty)
        assertEquals(false, OnlineState("luz", results = nothing.copy(offline = true)).isEmpty)
        assertEquals(false, OnlineState("luz", results = nothing.copy(failed = setOf(TrackSource.YOUTUBE))).isEmpty)
    }

    @Test
    fun `online albums and artists come with the songs, and their failure does not hide the songs`() = runTest(main.dispatcher) {
        val browser = FakeOnlineBrowser().apply {
            albums = listOf(OnlineAlbum("https://www.youtube.com/playlist?list=OLAK5uy_1", "Nectar", "Joji"))
            artists = listOf(OnlineArtist("https://www.youtube.com/channel/UC1", "Joji"))
        }
        val viewModel = SearchViewModel(SavedStateHandle(), library, catalog, browser, history, FakeAudioPreloader())
        viewModel.online.test {
            viewModel.onQueryChange("luz")
            var state = awaitItem()
            while (state.query != "luz" || state.loading) state = awaitItem()
            assertEquals(listOf("Nectar"), state.albums.map { it.title })
            assertEquals(listOf("Joji"), state.artists.map { it.name })
            assertEquals(false, state.browserFailed)

            browser.fails = true
            viewModel.retryOnline()
            state = awaitItem()
            while (state.loading) state = awaitItem()
            assertEquals(emptyList<OnlineAlbum>(), state.albums)
            assertEquals("no se dice que no hay", true, state.browserFailed)
            assertEquals(listOf("Luz en línea"), state.results.bySource[TrackSource.AUDIUS]?.map { it.title })
            cancelAndIgnoreRemainingEvents()
        }
    }

    private fun audiusTrack(id: String, title: String) = RemoteTrack(TrackSource.AUDIUS, id, title, "Faros", durationMs = 180_000)

    /** Un catálogo que primero entrega [first] y solo termina con [last] cuando se abre [gate] (la fuente más lenta). */
    private fun slowCatalog(first: OnlineSearchResults, last: OnlineSearchResults, gate: CompletableDeferred<Unit>) =
        object : OnlineCatalog by catalog {
            override fun searchProgressive(query: String) = flow {
                emit(first.copy(query = query))
                gate.await()
                emit(last.copy(query = query))
            }
        }

    @Test
    fun `the first partial with songs starts the prefetch with three songs, without waiting for the slowest source`() =
        runTest(main.dispatcher) {
            val songs = (1..5).map { audiusTrack("a$it", "Luz $it") }
            val gate = CompletableDeferred<Unit>()
            val slow = slowCatalog(
                first = OnlineSearchResults("luz", mapOf(TrackSource.AUDIUS to songs)),
                last = OnlineSearchResults("luz", mapOf(TrackSource.AUDIUS to songs, TrackSource.JAMENDO to emptyList())),
                gate = gate,
            )
            val resolver = FakeAudioPreloader()
            val viewModel = SearchViewModel(SavedStateHandle(), library, slow, FakeOnlineBrowser(), history, resolver)
            val collector = launch { viewModel.online.collect {} }

            viewModel.onQueryChange("luz")
            advanceUntilIdle()

            // La fuente lenta no ha contestado (la búsqueda sigue cargando) y la precarga ya salió.
            assertTrue(viewModel.online.value.loading)
            assertEquals(listOf(songs.take(3).map { it.source to it.sourceId }), resolver.preloaded)

            gate.complete(Unit)
            advanceUntilIdle()
            assertFalse(viewModel.online.value.loading)
            // La respuesta completa no repite la precarga.
            assertEquals(1, resolver.preloaded.size)
            collector.cancel()
        }

    @Test
    fun `a better source that arrives later and goes on top also gets its songs preloaded`() = runTest(main.dispatcher) {
        val audius = (1..4).map { audiusTrack("a$it", "Luz $it") }
        val youtube = (1..4).map { RemoteTrack(TrackSource.YOUTUBE, "y$it", "Luz $it", "Faros", durationMs = 180_000) }
        val gate = CompletableDeferred<Unit>()
        // Audius contesta primero; YouTube llega después con mejores resultados y queda arriba.
        val slow = slowCatalog(
            first = OnlineSearchResults("luz", mapOf(TrackSource.AUDIUS to audius)),
            last = OnlineSearchResults("luz", mapOf(TrackSource.YOUTUBE to youtube, TrackSource.AUDIUS to audius)),
            gate = gate,
        )
        val preloader = FakeAudioPreloader()
        val viewModel = SearchViewModel(SavedStateHandle(), library, slow, FakeOnlineBrowser(), history, preloader)
        val collector = launch { viewModel.online.collect {} }

        viewModel.onQueryChange("luz")
        advanceUntilIdle()
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf("a1", "a2", "a3"), preloader.preloaded.first().map { it.second })
        assertEquals(listOf("y1", "y2", "y3"), preloader.preloaded.last().map { it.second })
        assertEquals(2, preloader.preloaded.size)
        collector.cancel()
    }

    @Test
    fun `an empty partial does not use up the prefetch, the first one with songs does`() = runTest(main.dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val songs = listOf(audiusTrack("a1", "Luz 1"))
        val partials = flow {
            emit(OnlineSearchResults("luz", mapOf(TrackSource.JAMENDO to emptyList())))
            gate.await()
            emit(OnlineSearchResults("luz", mapOf(TrackSource.JAMENDO to emptyList(), TrackSource.AUDIUS to songs)))
        }
        val progressive = object : OnlineCatalog by catalog {
            override fun searchProgressive(query: String) = partials
        }
        val resolver = FakeAudioPreloader()
        val viewModel = SearchViewModel(SavedStateHandle(), library, progressive, FakeOnlineBrowser(), history, resolver)
        val collector = launch { viewModel.online.collect {} }

        viewModel.onQueryChange("luz")
        advanceUntilIdle()
        assertEquals(emptyList<Any>(), resolver.preloaded)

        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf(listOf(TrackSource.AUDIUS to "a1")), resolver.preloaded)
        collector.cancel()
    }

    @Test
    fun `typing something else cancels the pending prefetch of the previous text`() = runTest(main.dispatcher) {
        catalog.results[TrackSource.AUDIUS] = listOf(audiusTrack("a1", "Luz en línea"), audiusTrack("m1", "Marea en línea"))
        val resolver = FakeAudioPreloader()
        var cancelled = 0
        // La precarga se queda esperando (una resolución lenta) hasta que la cancelen.
        resolver.onPreload = {
            try {
                awaitCancellation()
            } finally {
                cancelled++
            }
        }
        val viewModel = SearchViewModel(SavedStateHandle(), library, catalog, FakeOnlineBrowser(), history, resolver)
        val collector = launch { viewModel.online.collect {} }

        viewModel.onQueryChange("luz")
        advanceUntilIdle()
        assertEquals(listOf(listOf(TrackSource.AUDIUS to "a1")), resolver.preloaded)
        assertEquals(0, cancelled)

        viewModel.onQueryChange("marea")
        advanceUntilIdle()
        assertEquals(1, cancelled)
        assertEquals(listOf(TrackSource.AUDIUS to "m1"), resolver.preloaded.last())
        collector.cancel()
    }

    @Test
    fun `a search that finds no songs prefetches nothing`() = runTest(main.dispatcher) {
        val resolver = FakeAudioPreloader()
        val viewModel = SearchViewModel(SavedStateHandle(), library, catalog, FakeOnlineBrowser(), history, resolver)
        val collector = launch { viewModel.online.collect {} }

        viewModel.onQueryChange("zzz")
        advanceUntilIdle()
        assertEquals(emptyList<Any>(), resolver.preloaded)
        collector.cancel()
    }
}
