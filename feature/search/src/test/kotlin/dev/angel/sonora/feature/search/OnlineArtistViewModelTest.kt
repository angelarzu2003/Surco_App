package dev.angel.sonora.feature.search

import androidx.lifecycle.SavedStateHandle
import dev.angel.sonora.core.domain.model.OnlineSearchResults
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.OnlineArtist
import dev.angel.sonora.core.domain.streaming.OnlineCatalog
import dev.angel.sonora.core.testing.FakeOnlineBrowser
import dev.angel.sonora.core.testing.FakeOnlineCatalog
import dev.angel.sonora.core.testing.FakeSimilarArtists
import dev.angel.sonora.core.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OnlineArtistViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private fun song(id: String, title: String, artist: String) = RemoteTrack(TrackSource.YOUTUBE, id, title, artist, durationMs = 200_000)

    /** YouTube que las primeras [emptyFirst] búsquedas no devuelve nada (como al abrir la app). */
    private class FlakyCatalog(private val songs: List<RemoteTrack>, private var emptyFirst: Int) : OnlineCatalog by FakeOnlineCatalog() {
        var calls = 0

        override suspend fun search(query: String): OnlineSearchResults {
            calls++
            return OnlineSearchResults(query, mapOf(TrackSource.YOUTUBE to if (emptyFirst-- > 0) emptyList() else songs))
        }

        override fun searchProgressive(query: String) = flow { emit(search(query)) }
    }

    private fun viewModel(catalog: OnlineCatalog, name: String, browser: FakeOnlineBrowser = FakeOnlineBrowser()) = OnlineArtistViewModel(
        SavedStateHandle(mapOf(OnlineArtistViewModel.ARG_NAME to name)),
        browser,
        catalog,
        FakeSimilarArtists(),
    )

    @Test
    fun `an empty first search is retried instead of leaving the page blank`() = runTest(main.dispatcher.scheduler) {
        val catalog = FlakyCatalog(listOf(song("k1", "Never Going Home", "Kungs")), emptyFirst = 1)
        val model = viewModel(catalog, "Kungs")
        advanceUntilIdle()
        assertEquals(listOf("Never Going Home"), model.state.value.songs.map { it.title })
        assertEquals(2, catalog.calls)
    }

    @Test
    fun `with nothing after the retries the page says so and offers to retry`() = runTest(main.dispatcher.scheduler) {
        val model = viewModel(FlakyCatalog(emptyList(), emptyFirst = 0), "Kungs")
        advanceUntilIdle()
        assertTrue(model.state.value.failed)
    }

    /** YouTube contestaba en 1 s y la última fuente en 15: la página se quedaba en blanco todo ese rato (23/12/2026). */
    @Test
    fun `the songs show as soon as youtube answers although another source never does`() = runTest(main.dispatcher.scheduler) {
        val catalog = object : OnlineCatalog by FakeOnlineCatalog() {
            override fun searchProgressive(query: String) = flow {
                emit(OnlineSearchResults(query, mapOf(TrackSource.AUDIUS to listOf(song("x", "Otra", "Kungs")))))
                emit(OnlineSearchResults(query, mapOf(TrackSource.YOUTUBE to listOf(song("k1", "Never Going Home", "Kungs")))))
                awaitCancellation()
            }
        }
        val model = viewModel(catalog, "Kungs")
        runCurrent()
        assertEquals(false, model.state.value.loading)
        assertEquals(listOf("Never Going Home"), model.state.value.songs.map { it.title })
    }

    /** YouTube Music bloqueado por un rato (23/12/2026): la búsqueda de canciones sí contestaba. */
    @Test
    fun `without its albums the page still shows its songs`() = runTest(main.dispatcher.scheduler) {
        val catalog = FlakyCatalog(listOf(song("k1", "Never Going Home", "Kungs")), emptyFirst = 0)
        val model = viewModel(catalog, "Kungs", FakeOnlineBrowser().apply { fails = true })
        advanceUntilIdle()
        assertEquals(false, model.state.value.failed)
        assertEquals(listOf("Never Going Home"), model.state.value.songs.map { it.title })
    }

    @Test
    fun `the artist counts although youtube writes the name with other signs`() = runTest(main.dispatcher.scheduler) {
        val songs = listOf(
            song("a1", "More Than You Know", "Axwell Λ Ingrosso"),
            song("a2", "Sun Is Shining", "Axwell /\\ Ingrosso"),
            song("a3", "Otra", "Axwell"),
        )
        val model = viewModel(FlakyCatalog(songs, emptyFirst = 0), "Axwell /\\ Ingrosso")
        advanceUntilIdle()
        assertEquals(listOf("More Than You Know", "Sun Is Shining"), model.state.value.songs.map { it.title })
    }

    /** Desde Acceso rápido o el nombre de una canción no llega foto: la página la busca y nunca queda en blanco. */
    @Test
    fun `without a photo the page uses the channel photo or the first cover`() = runTest(main.dispatcher.scheduler) {
        val songs = listOf(song("t1", "Let It Happen", "Tame Impala").copy(artworkUrl = "https://img/cancion.jpg"))
        val browser = FakeOnlineBrowser().apply {
            artists = listOf(
                OnlineArtist("u0", "Tame Impalas", "https://img/otro.jpg"),
                OnlineArtist("u1", "Tame Impala", "https://img/canal.jpg"),
            )
        }
        val withChannel = viewModel(FlakyCatalog(songs, emptyFirst = 0), "Tame Impala", browser)
        advanceUntilIdle()
        assertEquals("https://img/canal.jpg", withChannel.state.value.photo)
        val withoutChannel = viewModel(FlakyCatalog(songs, emptyFirst = 0), "Tame Impala")
        advanceUntilIdle()
        assertEquals("https://img/cancion.jpg", withoutChannel.state.value.photo)
    }
}
