package dev.angel.sonora.feature.downloads

import dev.angel.sonora.core.domain.model.DownloadSpaceProblem
import dev.angel.sonora.core.domain.model.DownloadStorage
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.DownloadSpace
import dev.angel.sonora.core.domain.streaming.ImprovableSong
import dev.angel.sonora.core.domain.streaming.QualityReview
import dev.angel.sonora.core.domain.streaming.ReviewStatus
import dev.angel.sonora.core.domain.streaming.VersionDownload
import dev.angel.sonora.core.testing.FakeDownloader
import dev.angel.sonora.core.testing.FakeNetworkStatus
import dev.angel.sonora.core.testing.FakeQualityImprover
import dev.angel.sonora.core.testing.FakeSettingsRepository
import dev.angel.sonora.core.testing.MainDispatcherRule
import dev.angel.sonora.core.testing.testTrack
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ImproveQualityViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val improver = FakeQualityImprover()
    private val downloader = FakeDownloader()
    private val settings = FakeSettingsRepository()
    private val network = FakeNetworkStatus()
    private val storage = MutableStateFlow(DownloadStorage(usedBytes = 0, limitBytes = null, freeBytes = 1_000 * MB, reserveBytes = 0))
    private val space = object : DownloadSpace {
        override suspend fun storage() = storage.value

        override fun observe(): Flow<DownloadStorage> = storage
    }
    private val viewModel by lazy { ImproveQualityViewModel(improver, downloader, settings, network, space) }

    @Test
    fun `it is only left in pause if the user paused it`() {
        improver.review.value = QualityReview(emptyMap(), total = 5, reviewed = 5, ReviewStatus.STOPPED)
        state { it.step == ReviewStep.DONE }
        assertEquals(emptyList<Boolean>(), improver.resumes)

        // Llegó una canción nueva: no la pausó nadie.
        improver.review.value = QualityReview(emptyMap(), total = 6, reviewed = 5, ReviewStatus.STOPPED)
        state { it.step == ReviewStep.PAUSED }
        assertEquals("también las nuevas", listOf(true), improver.resumes.distinct())
    }

    @Test
    fun `every song comes selected and in the highest quality found`() {
        improver.songs.value = listOf(song(1, HI_RES, FLAC, OPUS), song(2, OPUS))

        val state = state { it.choices.size == 2 }

        assertEquals(listOf(HI_RES, OPUS), state.choices.map { it.option })
        assertTrue(state.allSelected)
        assertNull(state.limit)
        assertEquals(listOf(QualityLevel.HI_RES, QualityLevel.LOSSLESS, QualityLevel.HIGH), state.levels)
    }

    @Test
    fun `a limit is for all of them, and afterwards each song can have its own`() {
        improver.songs.value = listOf(song(1, HI_RES, FLAC, OPUS), song(2, HI_RES, OPUS), song(3, OPUS))

        viewModel.limitTo(QualityLevel.LOSSLESS)
        assertEquals(listOf(FLAC, OPUS, OPUS), state { it.limit == QualityLevel.LOSSLESS }.choices.map { it.option })

        viewModel.pick(TrackId(1), QualityLevel.HIGH)
        assertEquals(listOf(OPUS, OPUS, OPUS), state { it.choices.first().option == OPUS }.choices.map { it.option })

        viewModel.limitTo(null)
        assertEquals(listOf(HI_RES, HI_RES, OPUS), state { it.limit == null }.choices.map { it.option })
    }

    @Test
    fun `songs can be left out one by one or all at once`() {
        improver.songs.value = listOf(song(1, FLAC), song(2, OPUS))

        viewModel.toggle(TrackId(1))
        val one = state { it.selected.size == 1 }
        assertEquals(listOf(2L), one.selected.map { it.id.value })
        assertFalse(one.allSelected)

        viewModel.toggleAll()
        assertTrue(state { it.selected.size == 2 }.allSelected)

        viewModel.toggleAll()
        assertTrue(state { it.selected.isEmpty() }.choices.none { it.selected })
        assertEquals(0, viewModel.download())
        assertTrue(improver.improved.isEmpty())
    }

    @Test
    fun `choosing the quality of a song also selects it`() {
        improver.songs.value = listOf(song(1, FLAC, OPUS))
        viewModel.toggle(TrackId(1))
        state { it.choices.isNotEmpty() && it.selected.isEmpty() }

        viewModel.pick(TrackId(1), QualityLevel.HIGH)

        assertEquals(listOf(OPUS), state { it.selected.isNotEmpty() }.selected.map { it.option })
    }

    @Test
    fun `it downloads the selected ones in their quality, and never those on their way`() {
        improver.songs.value = listOf(
            song(1, HI_RES, OPUS),
            song(2, OPUS),
            song(3, FLAC).copy(version = VersionDownload.Running(null)),
            song(4, FLAC).copy(version = VersionDownload.Failed),
        )
        viewModel.toggle(TrackId(2))
        val state = state { it.selected.size == 2 }
        assertTrue(state.allSelected.not())

        assertEquals(2, viewModel.download())

        assertEquals(mapOf(TrackId(1) to HI_RES, TrackId(4) to FLAC), improver.improved)
    }

    @Test
    fun `with everything on its way there is nothing to select`() {
        improver.songs.value = listOf(song(1, FLAC).copy(version = VersionDownload.Waiting))

        val state = state { it.choices.isNotEmpty() }

        assertFalse(state.anyAvailable)
        assertFalse(state.allSelected)
        assertEquals(0, viewModel.download())
    }

    @Test
    fun `it adds up what the selected ones weigh and warns if they will not fit`() {
        improver.songs.value = listOf(song(1, FLAC), song(2, OPUS), song(3, OPUS.copy(sizeBytes = null)))

        val state = state { it.choices.size == 3 }
        assertEquals(34 * MB, state.selectedBytes)
        assertFalse(state.sizeKnown)
        assertNull(state.spaceProblem)

        storage.update { it.copy(freeBytes = 20 * MB) }
        assertEquals(DownloadSpaceProblem.LOW_SPACE, state { it.spaceProblem != null }.spaceProblem)

        storage.update { it.copy(freeBytes = 1_000 * MB, limitBytes = 30 * MB) }
        assertEquals(DownloadSpaceProblem.LIMIT_REACHED, state { it.spaceProblem == DownloadSpaceProblem.LIMIT_REACHED }.spaceProblem)

        viewModel.toggleAll()
        assertNull(state { it.selected.isEmpty() }.spaceProblem)
    }

    @Test
    fun `it does not wait for Android to work out the free space`() {
        val slow = object : DownloadSpace {
            override suspend fun storage(): DownloadStorage = awaitCancellation()

            override fun observe(): Flow<DownloadStorage> = flow { emit(storage()) }
        }
        improver.songs.value = listOf(song(1, FLAC))

        val state = ImproveQualityViewModel(improver, downloader, settings, network, slow).state

        assertEquals(1, runBlocking { withTimeout(WAIT_MS) { state.filterNotNull().first { it.selected.isNotEmpty() } } }.selected.size)
    }

    @Test
    fun `it knows when downloads wait for Wi-Fi`() {
        settings.current.update { it.copy(streaming = it.streaming.copy(downloadOnWifiOnly = true)) }
        assertFalse(state { it.connection.wifiOnly }.connection.waitsForWifi)

        network.isMetered.value = true

        assertTrue(state { it.connection.metered }.connection.waitsForWifi)
    }

    @Test
    fun `it starts, starts over and pauses the search`() {
        viewModel.analyze()
        viewModel.analyze(again = true)
        viewModel.pause()

        assertEquals(listOf(false, true), improver.analyses)
        assertEquals(1, improver.pauses)
    }

    @Test
    fun `only its own downloads are deleted here, the files of the phone are left to Android`() {
        val download = testTrack(2).copy(source = TrackSource.YOUTUBE)
        val others = listOf(testTrack(1), download)
        runBlocking { downloader.enqueue(others) }

        viewModel.removeDownloads(others)

        assertEquals(listOf(others.first()), downloader.enqueued.map { it.first })
    }

    @Test
    fun `the search is told step by step`() {
        assertEquals(ReviewStep.NOTHING_TO_IMPROVE, review(total = 0).step)
        assertEquals(ReviewStep.NOT_STARTED, review(total = 10).step)
        assertEquals(ReviewStep.SEARCHING, review(total = 10, status = ReviewStatus.RUNNING).step)
        assertEquals(ReviewStep.WAITING_NETWORK, review(total = 10, reviewed = 4, ReviewStatus.WAITING_NETWORK).step)
        assertEquals(ReviewStep.RESTING, review(total = 10, reviewed = 4, ReviewStatus.RESTING).step)
        assertEquals(ReviewStep.PAUSED, review(total = 10, reviewed = 4).step)
        assertEquals(ReviewStep.DONE, review(total = 10, reviewed = 10).step)
    }

    private fun review(total: Int, reviewed: Int = 0, status: ReviewStatus = ReviewStatus.STOPPED) =
        QualityReview(mapOf(QualityLevel.LOW to total), total, reviewed, status)

    /** El primer estado que cumple [ready]: se arma en otro hilo. */
    private fun state(ready: (ImproveQualityUiState) -> Boolean): ImproveQualityUiState = runBlocking {
        withTimeout(WAIT_MS) { viewModel.state.filterNotNull().first(ready) }
    }

    private companion object {
        const val WAIT_MS = 10_000L
    }
}
