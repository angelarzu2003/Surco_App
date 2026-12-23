package dev.angel.sonora.feature.search

import androidx.lifecycle.SavedStateHandle
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.FlacWatch
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.QualityOption
import dev.angel.sonora.core.domain.streaming.QualityOptionsFinder
import dev.angel.sonora.core.domain.streaming.WatchedSong
import dev.angel.sonora.core.testing.MainDispatcherRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QualityOptionsViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val network = object : NetworkStatus {
        override val canStream = MutableStateFlow(true)
        override val isMetered = MutableStateFlow(false)
    }

    private val watch = object : FlacWatch {
        val songs = mutableSetOf<WatchedSong>()
        override suspend fun isWatching(song: WatchedSong) = song in songs
        override suspend fun setWatching(song: WatchedSong, watching: Boolean) {
            if (watching) songs += song else songs -= song
        }
    }

    @Test
    fun `without FLAC it offers the best online version and can keep looking`() = runTest(main.dispatcher) {
        val best = option(ProviderId.NEWPIPE, "audio/webm; codecs=\"opus\"")
        val onPhone = best.copy(remote = null)
        val viewModel = viewModel(FakeQualityOptionsFinder(listOf(onPhone, best), emptyList()))
        advanceUntilIdle()
        viewModel.searchFlac()
        advanceUntilIdle()
        assertEquals(best, viewModel.state.value.bestOnline)

        viewModel.watchFlac(true)
        advanceUntilIdle()
        assertEquals(1, watch.songs.size)

        // Más tarde sale: se muestra y el aviso ya no hace falta.
        val later = viewModel(FakeQualityOptionsFinder(listOf(best), listOf(option(ProviderId.OWNED_FLAC, "audio/flac"))))
        advanceUntilIdle()
        assertEquals(true, later.state.value.watchingFlac)
        later.searchFlac()
        advanceUntilIdle()
        assertEquals(0, watch.songs.size)
    }

    @Test
    fun `FLAC lookup runs only after the user requests it and adds the result`() = runTest(main.dispatcher) {
        val regular = option(ProviderId.NEWPIPE, "audio/webm; codecs=\"opus\"")
        val flac = option(ProviderId.OWNED_FLAC, "audio/flac")
        val finder = FakeQualityOptionsFinder(listOf(regular), listOf(flac))
        val viewModel = viewModel(finder)

        advanceUntilIdle()

        assertEquals(1, finder.regularSearches)
        assertEquals(0, finder.flacSearches)
        assertEquals(listOf(regular), viewModel.state.value.options)

        viewModel.searchFlac()
        advanceUntilIdle()

        assertEquals(1, finder.flacSearches)
        assertEquals(FlacSearchStatus.FOUND, viewModel.state.value.flacSearchStatus)
        assertEquals(listOf(flac, regular), viewModel.state.value.flacOptions + viewModel.state.value.options.orEmpty())
    }

    @Test
    fun `FLAC search waits until regular qualities finish`() = runTest(main.dispatcher) {
        val regular = option(ProviderId.NEWPIPE, "audio/webm; codecs=\"opus\"")
        val flac = option(ProviderId.OWNED_FLAC, "audio/flac")
        val regularGate = CompletableDeferred<List<QualityOption>>()
        val finder = FakeQualityOptionsFinder(listOf(regular), listOf(flac), regularGate = regularGate)
        val viewModel = viewModel(finder)

        runCurrent()
        assertNull(viewModel.state.value.options)

        viewModel.searchFlac()
        advanceUntilIdle()

        assertEquals(0, finder.flacSearches)
        assertEquals(FlacSearchStatus.NOT_SEARCHED, viewModel.state.value.flacSearchStatus)
        assertNull(viewModel.state.value.options)

        regularGate.complete(listOf(regular))
        advanceUntilIdle()

        assertEquals(listOf(regular), viewModel.state.value.options)
        viewModel.searchFlac()
        advanceUntilIdle()

        assertEquals(1, finder.flacSearches)
        assertEquals(FlacSearchStatus.FOUND, viewModel.state.value.flacSearchStatus)
        assertEquals(listOf(flac, regular), viewModel.state.value.flacOptions + viewModel.state.value.options.orEmpty())
    }

    @Test
    fun `an empty FLAC lookup reports that no song was found`() = runTest(main.dispatcher) {
        val regular = option(ProviderId.NEWPIPE, "audio/webm; codecs=\"opus\"")
        val finder = FakeQualityOptionsFinder(listOf(regular), emptyList())
        val viewModel = viewModel(finder)
        advanceUntilIdle()

        viewModel.searchFlac()
        advanceUntilIdle()

        assertEquals(FlacSearchStatus.NOT_FOUND, viewModel.state.value.flacSearchStatus)
        assertEquals(listOf(regular), viewModel.state.value.options)
    }

    @Test
    fun `it does not say there is no FLAC when another source already has it`() = runTest(main.dispatcher) {
        val viewModel = viewModel(FakeQualityOptionsFinder(listOf(option(ProviderId.JAMENDO, "audio/flac")), emptyList()))
        advanceUntilIdle()

        viewModel.searchFlac()
        advanceUntilIdle()

        assertEquals(FlacSearchStatus.FOUND, viewModel.state.value.flacSearchStatus)
    }

    @Test
    fun `a failed FLAC lookup is distinct from a missing song`() = runTest(main.dispatcher) {
        val finder = FakeQualityOptionsFinder(emptyList(), emptyList(), failFlacSearch = true)
        val viewModel = viewModel(finder)
        advanceUntilIdle()

        viewModel.searchFlac()
        advanceUntilIdle()

        assertEquals(FlacSearchStatus.FAILED, viewModel.state.value.flacSearchStatus)
    }

    private fun viewModel(finder: QualityOptionsFinder) = QualityOptionsViewModel(
        SavedStateHandle(
            mapOf(
                QualityOptionsViewModel.ARG_TITLE to "Song",
                QualityOptionsViewModel.ARG_ARTIST to "Artist",
                QualityOptionsViewModel.ARG_DURATION to 180_000L,
            ),
        ),
        finder,
        network,
        watch,
    )

    private fun option(provider: ProviderId, mimeType: String): QualityOption {
        val source = provider.source ?: TrackSource.YOUTUBE
        val remote = RemoteTrack(source, provider.key, "Song", "Artist", durationMs = 180_000)
        return QualityOption(
            remote = remote,
            title = "Song",
            artist = "Artist",
            candidate = StreamCandidate(provider, "https://example.test/${provider.key}", mimeType),
            sizeBytes = null,
            sizeEstimated = false,
        )
    }

    private class FakeQualityOptionsFinder(
        private val regular: List<QualityOption>,
        private val flac: List<QualityOption>,
        private val failFlacSearch: Boolean = false,
        private val regularGate: CompletableDeferred<List<QualityOption>>? = null,
    ) : QualityOptionsFinder {
        var regularSearches = 0
        var flacSearches = 0

        override suspend fun find(title: String, artist: String, durationMs: Long): List<QualityOption> {
            regularSearches++
            return regularGate?.await() ?: regular
        }

        override suspend fun findFlac(title: String, artist: String, durationMs: Long): List<QualityOption> {
            flacSearches++
            if (failFlacSearch) error("network failed")
            return flac
        }
    }
}
