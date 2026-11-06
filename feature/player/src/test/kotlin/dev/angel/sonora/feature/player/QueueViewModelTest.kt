package dev.angel.sonora.feature.player

import app.cash.turbine.test
import dev.angel.sonora.core.domain.model.PlaybackState
import dev.angel.sonora.core.domain.model.QueueItem
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.testing.FakeLibraryRepository
import dev.angel.sonora.core.testing.FakePlaybackController
import dev.angel.sonora.core.testing.MainDispatcherRule
import dev.angel.sonora.core.testing.testTrack
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class QueueViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val phone = testTrack(1, title = "Del teléfono")
    private val liked = testTrack(2, title = "Con Me gusta", liked = true).copy(source = TrackSource.YOUTUBE)
    private val fresh = testTrack(3, title = "Nueva").copy(source = TrackSource.YOUTUBE)
    private val downloaded = testTrack(4, title = "Descargada").copy(source = TrackSource.YOUTUBE, downloaded = true)

    private fun item(id: Long) = QueueItem("k$id", TrackId(id), "t$id", "a", null, 200_000)

    @Test
    fun `known music is what is on the phone, downloaded, liked or already played`() {
        assertTrue(QueueViewModel.isKnown(phone, emptySet()))
        assertTrue(QueueViewModel.isKnown(liked, emptySet()))
        assertTrue(QueueViewModel.isKnown(downloaded, emptySet()))
        assertFalse(QueueViewModel.isKnown(fresh, emptySet()))
        assertTrue(QueueViewModel.isKnown(fresh, setOf(fresh.id)))
    }

    @Test
    fun `the filters split the queue and only the online songs not downloaded can be downloaded`() = runTest {
        val library = FakeLibraryRepository().apply { tracks.value = listOf(phone, liked, fresh, downloaded) }
        val controller = FakePlaybackController().apply {
            mutableState.value = PlaybackState(queue = listOf(item(1), item(2), item(3), item(4)), currentIndex = 0)
        }
        val model = QueueViewModel(controller, library, NoDiscovery)
        model.visible.test {
            assertNull("Todo", expectMostRecentItem())
            model.setFilter(QueueFilter.DISCOVER)
            var visible = awaitItem()
            while (visible == null) visible = awaitItem()
            assertEquals(setOf(fresh.id), visible)
            model.setFilter(QueueFilter.KNOWN)
            assertEquals(setOf(phone.id, liked.id, downloaded.id), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(listOf(fresh, liked).map { it.id }.toSet(), model.tracks.value.notDownloaded.map { it.id }.toSet())
    }
}

internal object NoDiscovery : dev.angel.sonora.core.domain.recommendation.GenreDiscovery {
    override suspend fun page(seeds: List<dev.angel.sonora.core.domain.model.Track>, page: Int, popular: Boolean) =
        emptyList<dev.angel.sonora.core.domain.model.Track>()
}
