package dev.angel.sonora.feature.playlists

import androidx.lifecycle.SavedStateHandle
import dev.angel.sonora.core.domain.model.Mix
import dev.angel.sonora.core.domain.model.MixKind
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.Recommendation
import dev.angel.sonora.core.domain.model.RecommendationReason
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.recommendation.RecommendationAlgorithm
import dev.angel.sonora.core.domain.recommendation.Recommender
import dev.angel.sonora.core.testing.FakeIaModels
import dev.angel.sonora.core.testing.FakePlaylistCoverStore
import dev.angel.sonora.core.testing.FakePlaylistLinkImporter
import dev.angel.sonora.core.testing.FakePlaylistRepository
import dev.angel.sonora.core.testing.FakePlaylistTransfer
import dev.angel.sonora.core.testing.FakeRecommender
import dev.angel.sonora.core.testing.MainDispatcherRule
import dev.angel.sonora.core.testing.testTrack
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PlaylistDetailViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val id = PlaylistId(1)
    private val repository = FakePlaylistRepository()
    private val covers = FakePlaylistCoverStore()
    private val ia = FakeIaModels()
    private var recommender: Recommender = FakeRecommender()
    private val viewModel by lazy {
        PlaylistDetailViewModel(
            SavedStateHandle(mapOf(PLAYLIST_ID_ARG to 1L)),
            repository,
            covers,
            FakePlaylistTransfer(),
            FakePlaylistLinkImporter(),
            recommender,
            ia,
        )
    }

    @Test
    fun `a readable image becomes the cover`() = runTest {
        assertTrue(viewModel.changeCover("content://picker/42"))
        assertEquals("file:///covers/1.jpg", repository.covers[id])
    }

    @Test
    fun `an unreadable image leaves the cover unchanged`() = runTest {
        covers.importResult = null
        assertFalse(viewModel.changeCover("content://picker/broken"))
        assertFalse(id in repository.covers)
    }

    @Test
    fun `leaving the screen while the new cover is saved does not leave the list without one`() = runTest {
        val slow = CompletableDeferred<Unit>()
        covers.slow = slow
        val screen = launch { viewModel.changeCover("content://picker/42") }
        runCurrent()
        screen.cancel()
        slow.complete(Unit)
        screen.join()
        assertEquals("file:///covers/1.jpg", repository.covers[id])
    }

    @Test
    fun `removing the cover clears it and deletes the file`() {
        viewModel.removeCover()
        assertNull(repository.covers[id])
        assertEquals(listOf(id), covers.deleted)
    }

    @Test
    fun `suggest songs is only offered with the recommendations AI, and says when there is not enough data`() = runTest {
        backgroundScope.launch { viewModel.canSuggest.collect {} }
        assertFalse(viewModel.canSuggest.value)
        ia.choose(RecommendationAlgorithm.IA_LIGHT)
        advanceUntilIdle()
        assertTrue(viewModel.canSuggest.value)
        // Sin la IA (el recomendador de prueba no sugiere nada): "no hay suficientes datos".
        viewModel.suggest()
        advanceUntilIdle()
        assertEquals(SuggestionsState.NotEnough, viewModel.suggestions.value)
        viewModel.closeSuggestions()
        assertNull(viewModel.suggestions.value)
    }

    @Test
    fun `the suggestions that are missing are added even if one of them is already in the list`() = runTest {
        val songs = (1L..3).map { testTrack(it) }
        recommender = object : Recommender by recommender {
            override suspend fun playlistSuggestions(name: String, tracks: List<Track>) =
                Mix("suggestions", MixKind.SUGGESTIONS, name, songs.map { Recommendation(it, RecommendationReason.Popular, 1f) })
        }
        viewModel.suggest()
        advanceUntilIdle()
        repository.addTracks(id, listOf(songs[1].id), allowDuplicates = true)
        viewModel.addSuggestions(songs)
        advanceUntilIdle()
        assertEquals(songs.map { it.id }.toSet(), repository.added[id]?.toSet())
        assertEquals("sin repetir", 3, repository.added[id]?.size)
    }
}
