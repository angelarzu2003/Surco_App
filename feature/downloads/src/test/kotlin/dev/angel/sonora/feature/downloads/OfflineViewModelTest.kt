package dev.angel.sonora.feature.downloads

import dev.angel.sonora.core.domain.model.Download
import dev.angel.sonora.core.domain.model.DownloadState
import dev.angel.sonora.core.domain.model.DownloadStorage
import dev.angel.sonora.core.domain.model.DownloadedVideo
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.repository.DownloadedVideos
import dev.angel.sonora.core.domain.streaming.DownloadActivity
import dev.angel.sonora.core.domain.streaming.DownloadSpace
import dev.angel.sonora.core.domain.streaming.Downloader
import dev.angel.sonora.core.testing.FakeDownloadStore
import dev.angel.sonora.core.testing.FakeLibraryRepository
import dev.angel.sonora.core.testing.FakePlaylistRepository
import dev.angel.sonora.core.testing.FakeSettingsRepository
import dev.angel.sonora.core.testing.MainDispatcherRule
import dev.angel.sonora.core.testing.testTrack
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class OfflineViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val store = FakeDownloadStore()
    private val asked = LinkedBlockingQueue<List<Track>>()
    private val activity = MutableStateFlow(DownloadActivity(running = true))
    private val downloader = object : Downloader {
        override val activity: Flow<DownloadActivity> = this@OfflineViewModelTest.activity

        override suspend fun enqueue(tracks: List<Track>, preferred: StreamCandidate?) {
            asked += tracks
        }

        override suspend fun remove(track: Track) = Unit
    }
    private val space = object : DownloadSpace {
        private val storage = DownloadStorage(usedBytes = 0, limitBytes = null, freeBytes = 0, reserveBytes = 0)

        override suspend fun storage() = storage

        override fun observe(): Flow<DownloadStorage> = flowOf(storage)
    }
    private val videos = object : DownloadedVideos {
        override fun observe(): Flow<List<DownloadedVideo>> = flowOf(emptyList())

        override suspend fun delete(video: DownloadedVideo): Boolean = false
    }

    private fun viewModel() =
        OfflineViewModel(FakeSettingsRepository(), store, downloader, space, FakeLibraryRepository(), FakePlaylistRepository(), videos)

    private fun download(id: Long, state: DownloadState) =
        Download(testTrack(id), state, downloadedBytes = 0, totalBytes = null, provider = null, createdAtMs = 0)

    @Test
    fun `retry asks again for the failed songs only`() {
        store.all.value = listOf(
            download(1, DownloadState.DONE),
            download(2, DownloadState.FAILED),
            download(3, DownloadState.RUNNING),
            download(4, DownloadState.FAILED),
        )

        viewModel().retryFailed()

        assertEquals(listOf(2L, 4L), asked.poll(WAIT_S, TimeUnit.SECONDS)?.map { it.id.value })
    }

    @Test
    fun `with nothing failed nothing is asked`() {
        store.all.value = listOf(download(1, DownloadState.DONE))

        viewModel().retryFailed()

        assertNull(asked.poll(SHORT_WAIT_MS, TimeUnit.MILLISECONDS))
    }

    @Test
    fun `it only says downloading when something is`() = runBlocking {
        store.all.value = listOf(download(1, DownloadState.QUEUED), download(2, DownloadState.QUEUED))
        val model = viewModel()

        assertNull(withTimeout(WAIT_S * 1_000) { model.state.first { !it.loading } }.waiting)

        activity.value = DownloadActivity(running = false, needsCharger = true)

        val waiting = withTimeout(WAIT_S * 1_000) { model.state.first { it.waiting != null } }
        assertEquals(2, waiting.pending)
        assertEquals(true, waiting.waiting?.needsCharger)
    }

    private companion object {
        const val WAIT_S = 5L
        const val SHORT_WAIT_MS = 200L
    }
}
