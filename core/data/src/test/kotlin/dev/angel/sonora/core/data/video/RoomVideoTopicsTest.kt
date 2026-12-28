package dev.angel.sonora.core.data.video

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.data.DatabaseTest
import dev.angel.sonora.core.domain.model.VideoResult
import dev.angel.sonora.core.domain.model.VideoTopic
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomVideoTopicsTest : DatabaseTest() {

    private val topics by lazy { RoomVideoTopics(db.videoTopicDao()) }

    private fun video(id: String, live: Boolean = false) =
        VideoResult(id, "Video $id", "Canal", durationMs = 60_000, thumbnailUrl = null, views = 10, isLive = live)

    private suspend fun saved() = topics.observe().first()

    @Test
    fun `a search is kept with its videos in order and without live ones`() = runTest {
        topics.searched("shakira", listOf(video("b"), video("vivo", live = true), video("a"), video("b")))

        val topic = saved().single()
        assertEquals("shakira", topic.label)
        assertEquals(VideoTopic.Kind.SEARCH, topic.kind)
        assertEquals(listOf("b", "a"), topic.videos.map { it.id })
        assertEquals(10L, topic.videos.first().views)
    }

    @Test
    fun `searching the same thing again counts once more and keeps only the new videos`() = runTest {
        topics.searched("Café Tacvba", listOf(video("a"), video("b")))
        topics.searched("cafe tacvba", listOf(video("c")))

        val topic = saved().single()
        assertEquals(2, topic.times)
        assertEquals(listOf("c"), topic.videos.map { it.id })
    }

    @Test
    fun `asking for others changes the videos but not how often it was searched`() = runTest {
        topics.searched("gatos", listOf(video("a")))
        val before = saved().single()

        topics.renew(before, listOf(video("b")))
        assertEquals(before.copy(videos = listOf(video("b"))), saved().single())

        topics.renew(before, emptyList())
        assertEquals("sin respuesta se queda como estaba", listOf("b"), saved().single().videos.map { it.id })

        topics.forget(before)
        topics.renew(before, listOf(video("c")))
        assertTrue("lo borrado no vuelve", saved().isEmpty())
    }

    @Test
    fun `searches and opened videos are cleared separately`() = runTest {
        topics.searched("gatos", listOf(video("a")))
        topics.opened(video("x"), listOf(video("b")))
        topics.opened(video("sin parecidos"), emptyList())

        assertEquals(2, saved().size)
        topics.clear(VideoTopic.Kind.SEARCH)
        assertEquals(listOf("Video x"), saved().map { it.label })
        topics.clear(VideoTopic.Kind.OPENED)
        assertTrue(saved().isEmpty())
    }

    @Test
    fun `only the latest searches are kept`() = runTest {
        repeat(35) { topics.searched("búsqueda $it", listOf(video("v$it"))) }
        assertEquals(30, saved().size)
    }
}
