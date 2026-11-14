package dev.angel.sonora.feature.home

import app.cash.turbine.test
import dev.angel.sonora.core.domain.config.LibraryConfig
import dev.angel.sonora.core.domain.model.HomeRecommendations
import dev.angel.sonora.core.domain.model.Mix
import dev.angel.sonora.core.domain.model.MixKind
import dev.angel.sonora.core.domain.model.Recommendation
import dev.angel.sonora.core.domain.model.RecommendationReason
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.StreamResolver
import dev.angel.sonora.core.testing.FakeAudioPreloader
import dev.angel.sonora.core.testing.FakeLibraryRepository
import dev.angel.sonora.core.testing.FakeLibraryScanner
import dev.angel.sonora.core.testing.FakePlaylistRepository
import dev.angel.sonora.core.testing.FakeRecommender
import dev.angel.sonora.core.testing.MainDispatcherRule
import dev.angel.sonora.core.testing.testTrack
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HomeViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val library = FakeLibraryRepository()
    private val scanner = FakeLibraryScanner()
    private val recommender = FakeRecommender()
    private val resolver = FakeAudioPreloader()
    private val viewModel by lazy { HomeViewModel(library, FakePlaylistRepository(), scanner, recommender, LibraryConfig(), resolver) }

    @Test
    fun `the first online songs of each section get their address ahead of time, once`() = runTest {
        val online = (1L..4L).map {
            testTrack(it).copy(source = TrackSource.YOUTUBE, uri = RemoteTrack.remoteUri(TrackSource.YOUTUBE, "v$it"))
        }
        val local = testTrack(9)
        fun mix(kind: MixKind, tracks: List<Track>) =
            Mix(kind.name, kind, "", tracks.map { Recommendation(it, RecommendationReason.Session, 1f) })
        recommender.home.value = HomeRecommendations(
            forYou = mix(MixKind.FOR_YOU, listOf(local) + online),
            discoveries = mix(MixKind.DISCOVERIES, online.drop(1)),
        )

        viewModel.uiState.test {
            expectMostRecentItem()
            // Las del teléfono no se piden; la 2 sale en las dos secciones y se pide una vez.
            assertEquals(listOf("v1", "v2", "v3"), resolver.preloaded.flatten().map { it.second })
            recommender.home.value = recommender.home.value.copy(provisional = false)
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(3, resolver.preloaded.flatten().size)
    }

    @Test
    fun `the first quick picks are preloaded before the other sections`() = runTest {
        val online = (1L..6L).map {
            testTrack(it).copy(source = TrackSource.YOUTUBE, uri = RemoteTrack.remoteUri(TrackSource.YOUTUBE, "q$it"))
        }
        library.tracks.value = online
        library.mostPlayed.value = online
        val other = testTrack(20).copy(source = TrackSource.YOUTUBE, uri = RemoteTrack.remoteUri(TrackSource.YOUTUBE, "m1"))
        recommender.home.value = HomeRecommendations(
            forYou = Mix("forYou", MixKind.FOR_YOU, "", listOf(Recommendation(other, RecommendationReason.Session, 1f))),
        )

        viewModel.uiState.test {
            val state = expectMostRecentItem()
            val quick = state.quickPicks.take(4).map { RemoteTrack.parseUri(it.uri)?.second }
            val asked = resolver.preloaded.flatten().map { it.second }
            assertEquals("las 4 de arriba primero", quick, asked.take(4))
            assertTrue("y después las demás secciones", "m1" in asked)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `without listening history quick picks use the newest songs`() = runTest {
        val tracks = (1L..6L).map { testTrack(it) }
        library.tracks.value = tracks
        library.mostPlayed.value = tracks.take(2)

        viewModel.uiState.test {
            val state = expectMostRecentItem()
            assertFalse(state.loading)
            assertEquals(6, state.trackCount)
            assertEquals(tracks, state.quickPicks)
        }
    }

    @Test
    fun `with enough history quick picks use the most played songs`() = runTest {
        val tracks = (1L..6L).map { testTrack(it) }
        library.tracks.value = tracks
        library.mostPlayed.value = tracks.reversed().take(4)

        viewModel.uiState.test {
            assertEquals(tracks.reversed().take(4), expectMostRecentItem().quickPicks)
        }
    }

    @Test
    fun `playing a song does not reorder the sections under the finger`() = runTest {
        val tracks = (1L..6L).map { testTrack(it) }
        library.tracks.value = tracks
        library.mostPlayed.value = tracks.take(4)
        library.recentlyPlayed.value = tracks.take(3)

        viewModel.uiState.test {
            assertEquals(tracks.take(4), expectMostRecentItem().quickPicks)
            // Se escucha la 4: en la base pasa a ser la más escuchada y la más reciente.
            library.mostPlayed.value = listOf(tracks[3], tracks[0], tracks[1], tracks[2])
            library.recentlyPlayed.value = listOf(tracks[3]) + tracks.take(3)
            val state = expectMostRecentItem()
            assertEquals(tracks.take(4), state.quickPicks)
            assertEquals(tracks.take(3) + tracks[3], state.listenAgain)
        }
    }

    @Test
    fun `rescan asks the scanner`() {
        viewModel.rescan()
        assertEquals(1, scanner.scans)
    }
}
