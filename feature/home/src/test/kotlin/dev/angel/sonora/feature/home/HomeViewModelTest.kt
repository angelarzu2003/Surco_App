package dev.angel.sonora.feature.home

import app.cash.turbine.test
import dev.angel.sonora.core.domain.config.LibraryConfig
import dev.angel.sonora.core.domain.model.HomeRecommendations
import dev.angel.sonora.core.domain.model.Mix
import dev.angel.sonora.core.domain.model.MixKind
import dev.angel.sonora.core.domain.model.QuickAccessItem
import dev.angel.sonora.core.domain.model.QuickAccessTarget
import dev.angel.sonora.core.domain.model.Recommendation
import dev.angel.sonora.core.domain.model.RecommendationReason
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.recommendation.IaKeyStatus
import dev.angel.sonora.core.domain.recommendation.IaModelsState
import dev.angel.sonora.core.domain.recommendation.RecommendationAlgorithm
import dev.angel.sonora.core.domain.repository.QuickAccessRepository
import dev.angel.sonora.core.domain.streaming.StreamResolver
import dev.angel.sonora.core.testing.FakeAudioPreloader
import dev.angel.sonora.core.testing.FakeIaModels
import dev.angel.sonora.core.testing.FakeLibraryRepository
import dev.angel.sonora.core.testing.FakeLibraryScanner
import dev.angel.sonora.core.testing.FakePlaylistRepository
import dev.angel.sonora.core.testing.FakeRecommender
import dev.angel.sonora.core.testing.FakeSettingsRepository
import dev.angel.sonora.core.testing.MainDispatcherRule
import dev.angel.sonora.core.testing.testTrack
import kotlinx.coroutines.flow.flowOf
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
    private val quickAccess = object : QuickAccessRepository {
        var reshuffles = 0
        override fun observe() = flowOf(emptyList<QuickAccessItem>())
        override suspend fun setPinned(target: QuickAccessTarget, pinned: Boolean) = Unit
        override suspend fun hide(target: QuickAccessTarget) = Unit
        override fun reshuffle() {
            reshuffles++
        }
    }
    private val iaModels = FakeIaModels()
    private val viewModel by lazy {
        HomeViewModel(
            library,
            FakePlaylistRepository(),
            scanner,
            recommender,
            LibraryConfig(),
            resolver,
            quickAccess,
            FakeSettingsRepository(),
            iaModels,
        )
    }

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
            // Las del teléfono no se piden; las de "Para ti" van primero y las repetidas se piden una vez.
            assertEquals(listOf("v1", "v2", "v3", "v4"), resolver.preloaded.flatten().map { it.second })
            recommender.home.value = recommender.home.value.copy(provisional = false)
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(4, resolver.preloaded.flatten().size)
    }

    @Test
    fun `the first column of quick picks (for you) is preloaded before the other sections`() = runTest {
        fun online(id: String, n: Long) =
            testTrack(n).copy(source = TrackSource.YOUTUBE, uri = RemoteTrack.remoteUri(TrackSource.YOUTUBE, id))
        fun mix(kind: MixKind, tracks: List<Track>) =
            Mix(kind.name, kind, "", tracks.map { Recommendation(it, RecommendationReason.Session, 1f) })
        val forYou = (1L..6L).map { online("q$it", it) }
        recommender.home.value = HomeRecommendations(
            forYou = mix(MixKind.FOR_YOU, forYou),
            discoveries = mix(MixKind.DISCOVERIES, listOf(online("d1", 20), online("d2", 21), online("d3", 22))),
        )

        viewModel.uiState.test {
            expectMostRecentItem()
            val asked = resolver.preloaded.flatten().map { it.second }
            // Las 4 que se ven de "Selecciones rápidas" y después 2 de cada sección.
            assertEquals(listOf("q1", "q2", "q3", "q4", "d1", "d2"), asked)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `the language stations appear when the AI changes, without reopening the app`() = runTest {
        viewModel.uiState.test {
            assertEquals(null, expectMostRecentItem().languages)
            recommender.languages = listOf("jpn")
            iaModels.choose(RecommendationAlgorithm.IA_LIGHT)
            assertEquals(listOf("jpn"), expectMostRecentItem().languages)
        }
    }

    @Test
    fun `the language stations appear when the key of an encrypted model arrives`() = runTest {
        iaModels.state.value = IaModelsState(algorithm = RecommendationAlgorithm.IA_LIGHT, key = IaKeyStatus.Pending)
        viewModel.uiState.test {
            assertEquals(null, expectMostRecentItem().languages)
            recommender.languages = listOf("jpn")
            iaModels.state.value = iaModels.state.value.copy(key = IaKeyStatus.Ready)
            assertEquals(listOf("jpn"), expectMostRecentItem().languages)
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
