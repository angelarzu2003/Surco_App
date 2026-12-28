package dev.angel.sonora.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoFeedTest {

    private val now = 1_000 * DAY

    private fun videos(prefix: String, count: Int, channel: (Int) -> String = { "Canal $prefix$it" }) =
        List(count) { VideoResult("$prefix$it", "Video $prefix$it", channel(it), durationMs = 60_000, thumbnailUrl = null) }

    private fun topic(label: String, daysAgo: Int, videos: List<VideoResult>, times: Int = 1) =
        VideoTopic(label, label, VideoTopic.Kind.SEARCH, now - daysAgo * DAY, times, videos)

    private fun ids(vararg topics: VideoTopic, seen: Set<String> = emptySet(), turn: Int = 0) =
        VideoFeed.mix(topics.toList(), seen, now, turn).map { it.video.id }

    @Test
    fun `the searches take turns, the most recent first`() {
        assertEquals(listOf("b0", "a0", "b1", "a1"), ids(topic("a", 5, videos("a", 2)), topic("b", 0, videos("b", 2))))
    }

    @Test
    fun `what is searched often stays on top for longer`() {
        assertEquals("a0", ids(topic("a", 3, videos("a", 1), times = 5), topic("b", 0, videos("b", 1))).first())
    }

    @Test
    fun `watched, live and repeated videos are left out`() {
        val live = videos("vivo", 1).map { it.copy(isLive = true) }
        val a = topic("a", 0, videos("a", 3) + live)
        assertEquals(listOf("a0", "a2"), ids(a, topic("b", 1, videos("a", 3)), seen = setOf("a1")))
    }

    @Test
    fun `two in a row from the same channel only when there is nothing else`() {
        val list = videos("a", 4) { if (it < 2) "Uno" else "Dos" }
        assertEquals(listOf("a0", "a2", "a1", "a3"), ids(topic("a", 0, list)))
    }

    @Test
    fun `asking for others changes what comes first without losing any`() {
        val a = topic("a", 0, videos("a", 10))
        assertNotEquals(ids(a).first(), ids(a, turn = 1).first())
        assertEquals(ids(a).toSet(), ids(a, turn = 1).toSet())
        assertTrue(ids(topic("vacío", 0, emptyList()), turn = 3).isEmpty())
    }

    private companion object {
        const val DAY = 86_400_000L
    }
}
