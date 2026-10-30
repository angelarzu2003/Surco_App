package dev.angel.sonora.core.data.video

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.data.DatabaseTest
import dev.angel.sonora.core.domain.model.VideoResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomVideoHistoryTest : DatabaseTest() {

    private val video = VideoResult("dQw4w9WgXcQ", "Never Gonna Give You Up", "Rick Astley", 213_000, "https://i.ytimg.com/x.jpg")

    @Test
    fun `remembers where a video was left, newest first, and forgets the first seconds`() = runTest {
        val history = RoomVideoHistory(db.videoHistoryDao())
        history.save(video, 95_000)
        history.save(video.copy(id = "otroVideo00"), 3_000)

        assertEquals(95_000L, history.position(video.id))
        assertNull("3 s no es \"seguir viendo\"", history.position("otroVideo00"))
        val watched = history.observe().first()
        assertEquals(listOf("otroVideo00", video.id), watched.map { it.video.id })
        assertEquals(95_000f / 213_000f, watched.last().progress!!, 0.001f)
    }

    @Test
    fun `a video watched to the end starts over next time, and can be removed`() = runTest {
        val history = RoomVideoHistory(db.videoHistoryDao())
        history.save(video, 205_000)
        assertNull(history.position(video.id))

        history.remove(video.id)
        assertEquals(emptyList<Any>(), history.observe().first())
    }
}
