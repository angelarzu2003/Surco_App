package dev.angel.sonora.ui

import dev.angel.sonora.core.domain.repository.ArtworkLookup
import dev.angel.sonora.core.domain.repository.ArtworkSearch
import dev.angel.sonora.core.domain.repository.SongMatch
import dev.angel.sonora.core.domain.repository.SongQuery
import dev.angel.sonora.core.testing.FakeArtworkFixer
import dev.angel.sonora.core.testing.MainDispatcherRule
import dev.angel.sonora.core.testing.testTrack
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ArtworkPickerViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val matches = listOf(
        SongMatch("ACCHUMA", "7CO", "ACCHUMA", "https://cdn/acchuma.jpg"),
        SongMatch("7co", "ACCHUMA", "", "https://i.ytimg.com/vi/abcdefghijk/sddefault.jpg"),
    )
    private val fixer = FakeArtworkFixer()
    private val search = object : ArtworkSearch {
        override suspend fun identify(query: SongQuery): SongMatch? = null
        override suspend fun download(url: String): ByteArray = error("la baja quien liga la carátula")
        override suspend fun candidates(text: String, limit: Int): List<SongMatch> = matches
    }

    @Test
    fun `an artwork that cannot be downloaded keeps the results and says so`() = runTest {
        val viewModel = ArtworkPickerViewModel(search, fixer)
        viewModel.search("acchuma")
        advanceUntilIdle()
        assertEquals(PickerState.Results(matches), viewModel.state.value)

        fixer.chosen = ArtworkLookup.OFFLINE
        viewModel.choose(testTrack(1), matches.last())
        advanceUntilIdle()
        assertEquals(PickerState.Results(matches, notDownloaded = true), viewModel.state.value)

        fixer.chosen = ArtworkLookup.FOUND
        viewModel.choose(testTrack(1), matches.first())
        advanceUntilIdle()
        assertEquals(PickerState.Chosen, viewModel.state.value)
    }
}
