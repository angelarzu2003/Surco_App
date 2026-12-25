package dev.angel.sonora.feature.explore

import androidx.lifecycle.SavedStateHandle
import dev.angel.sonora.core.domain.model.ExploreGenre
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.testing.FakeNetworkStatus
import dev.angel.sonora.core.testing.FakeOnlineCatalog
import dev.angel.sonora.core.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ExploreViewModelTest {

    @get:Rule
    val main = MainDispatcherRule(UnconfinedTestDispatcher())

    private val network = FakeNetworkStatus()

    private val catalog = FakeOnlineCatalog().apply {
        sources.value = setOf(TrackSource.AUDIUS, TrackSource.JAMENDO, TrackSource.YOUTUBE)
        results[TrackSource.AUDIUS] = listOf(RemoteTrack(TrackSource.AUDIUS, "a1", "On The Floor", "Ciara Graves", durationMs = 1))
        failing = setOf(TrackSource.JAMENDO)
    }

    @Test
    fun `one section per browsable source, failures are shown per section and retry recovers`() = runTest {
        val viewModel = ExploreViewModel(SavedStateHandle(), catalog, network)
        val sections = viewModel.state.value.sections.associate { it.source to it.state }

        // YouTube no tiene tendencias por API: no aparece.
        assertEquals(setOf(TrackSource.AUDIUS, TrackSource.JAMENDO), sections.keys)
        assertEquals(listOf("On The Floor"), (sections[TrackSource.AUDIUS] as SectionState.Ready).tracks.map { it.title })
        assertEquals(SectionState.Failed, sections[TrackSource.JAMENDO])

        catalog.failing = emptySet()
        viewModel.retry()
        assertTrue(viewModel.state.value.sections.all { it.state is SectionState.Ready })
    }

    @Test
    fun `offline shows a notice and reloads by itself when the network returns`() = runTest {
        network.canStream.value = false
        val viewModel = ExploreViewModel(SavedStateHandle(), catalog, network)
        assertTrue(viewModel.state.value.offline)

        catalog.failing = emptySet()
        network.canStream.value = true
        assertEquals(false, viewModel.state.value.offline)
        assertTrue(viewModel.state.value.sections.all { it.state is SectionState.Ready })
    }

    @Test
    fun `the genre comes from navigation`() = runTest {
        val viewModel = ExploreViewModel(SavedStateHandle(mapOf("genre" to ExploreGenre.JAZZ.name)), catalog, network)
        assertEquals(ExploreGenre.JAZZ, viewModel.state.value.genre)
    }

    @Test
    fun `hour long mixes are left out unless there is nothing else`() = runTest {
        // El catálogo de prueba busca por el título: las dos llevan lo que se busca en Pop.
        val song = RemoteTrack(TrackSource.YOUTUBE, "y1", "Espresso - Pop Hits", "Sabrina Carpenter", durationMs = 175_000)
        val mix = RemoteTrack(TrackSource.YOUTUBE, "y2", "Pop Hits 2026", "Mixes", durationMs = 5_400_000)
        val pop = SavedStateHandle(mapOf("genre" to ExploreGenre.POP.name))
        fun titles(model: ExploreViewModel): List<String> {
            val youtube = model.state.value.sections.first { it.source == TrackSource.YOUTUBE }
            return (youtube.state as SectionState.Ready).tracks.map { it.title }
        }

        catalog.results[TrackSource.YOUTUBE] = listOf(mix, song)
        assertEquals(listOf("Espresso - Pop Hits"), titles(ExploreViewModel(pop, catalog, network)))

        catalog.results[TrackSource.YOUTUBE] = listOf(mix)
        assertEquals(listOf("Pop Hits 2026"), titles(ExploreViewModel(pop, catalog, network)))
    }

    @Test
    fun `no online sources means an empty explore`() = runTest {
        catalog.sources.value = emptySet()
        val viewModel = ExploreViewModel(SavedStateHandle(), catalog, network)
        assertEquals(emptySet<TrackSource>(), viewModel.state.value.sources)
        assertTrue(viewModel.state.value.sections.isEmpty())
    }
}
