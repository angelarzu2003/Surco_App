package dev.angel.sonora.feature.search

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.OnlineAlbum
import dev.angel.sonora.core.domain.streaming.OnlineArtist
import dev.angel.sonora.core.testing.FakeLibraryRepository
import dev.angel.sonora.core.testing.FakeOnlineBrowser
import dev.angel.sonora.core.testing.FakeOnlineCatalog
import dev.angel.sonora.core.testing.FakeSearchHistory
import dev.angel.sonora.core.testing.FakeStreamResolver
import dev.angel.sonora.core.testing.MainDispatcherRule
import dev.angel.sonora.core.testing.testTrack
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        val viewModel = SearchViewModel(SavedStateHandle(), library, catalog, FakeOnlineBrowser(), history, FakeStreamResolver())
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
        SearchViewModel(handle, library, catalog, FakeOnlineBrowser(), history, FakeStreamResolver()).apply {
            onQueryChange("marea")
            onFilterChange(SearchFilter.ALBUMS)
        }
        val restored = SearchViewModel(handle, library, catalog, FakeOnlineBrowser(), history, FakeStreamResolver())
        assertEquals("marea", restored.query.value)
        assertEquals(SearchFilter.ALBUMS, restored.filter.value)
    }

    @Test
    fun `online search waits longer, groups by source and reports sources that failed`() = runTest(main.dispatcher) {
        catalog.failing = setOf(TrackSource.JAMENDO)
        val viewModel = SearchViewModel(SavedStateHandle(), library, catalog, FakeOnlineBrowser(), history, FakeStreamResolver())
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
        val viewModel = SearchViewModel(SavedStateHandle(), library, catalog, FakeOnlineBrowser(), history, FakeStreamResolver())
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
        val viewModel = SearchViewModel(SavedStateHandle(), library, catalog, FakeOnlineBrowser(), history, FakeStreamResolver())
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
    fun `confirming or using a suggestion remembers the search`() = runTest(main.dispatcher) {
        val viewModel = SearchViewModel(SavedStateHandle(), library, catalog, FakeOnlineBrowser(), history, FakeStreamResolver())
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
        val viewModel = SearchViewModel(SavedStateHandle(), library, catalog, FakeOnlineBrowser(), history, FakeStreamResolver())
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

    @Test
    fun `online albums and artists come with the songs, and their failure does not hide the songs`() = runTest(main.dispatcher) {
        val browser = FakeOnlineBrowser().apply {
            albums = listOf(OnlineAlbum("https://www.youtube.com/playlist?list=OLAK5uy_1", "Nectar", "Joji"))
            artists = listOf(OnlineArtist("https://www.youtube.com/channel/UC1", "Joji"))
        }
        val viewModel = SearchViewModel(SavedStateHandle(), library, catalog, browser, history, FakeStreamResolver())
        viewModel.online.test {
            viewModel.onQueryChange("luz")
            var state = awaitItem()
            while (state.query != "luz" || state.loading) state = awaitItem()
            assertEquals(listOf("Nectar"), state.albums.map { it.title })
            assertEquals(listOf("Joji"), state.artists.map { it.name })

            browser.fails = true
            viewModel.retryOnline()
            state = awaitItem()
            while (state.loading) state = awaitItem()
            assertEquals(emptyList<OnlineAlbum>(), state.albums)
            assertEquals(listOf("Luz en línea"), state.results.bySource[TrackSource.AUDIUS]?.map { it.title })
            cancelAndIgnoreRemainingEvents()
        }
    }
}
