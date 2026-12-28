package dev.angel.sonora.engine.playback

import android.content.Context
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.testing.FakeLibraryRepository
import dev.angel.sonora.core.testing.testTrack
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class LiveQueueTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val player = ExoPlayer.Builder(context).build()
    private val scope = CoroutineScope(Job() + Dispatchers.Main)
    private val queue = LiveQueue(context)
    private val session = LastSession(context, FakeLibraryRepository(), queue::toSave)

    @After
    fun release() {
        scope.cancel()
        player.release()
    }

    @Test
    fun `it changes everywhere in the queue without touching what is on`() {
        put("track:1#a", "track:2#r-b", "track:1#c", current = 1)
        queue.started(player)

        val change = replace(1, with = 9)

        assertEquals(listOf("track:9#a", "track:2#r-b", "track:9#c"), ids())
        assertEquals("sonora", player.getMediaItemAt(0).localConfiguration?.uri?.scheme)
        assertEquals("track:2#r-b", player.currentMediaItem?.mediaId)
        assertTrue("ya no hace falta la de antes", change.isCompleted)
    }

    @Test
    fun `the one that is on waits for its turn to end, and for the fade out`() {
        put("track:1#a", "track:2#b", current = 0)
        queue.started(player)

        val change = replace(1, with = 9)
        assertEquals(listOf("track:1#a", "track:2#b"), ids())

        player.seekToNextMediaItem()
        settle()
        assertEquals(listOf("track:9#a", "track:2#b"), ids())
        assertFalse(change.isCompleted)

        afterTheFade()
        assertTrue(change.isCompleted)
    }

    @Test
    fun `closing the app while it was on brings back the new one next time`() {
        put("track:1#a", "track:2#b", current = 0)
        queue.started(player)
        val change = replace(1, with = 9)

        session.save(player)
        player.release()
        queue.stopped()
        settle()
        assertEquals(listOf("track:9#a", "track:2#b"), session.read()?.ids)

        afterTheFade()
        assertTrue(change.isCompleted)
    }

    @Test
    fun `with the player off it changes in the saved queue`() {
        put("track:1#a", "track:2#b", current = 0)
        session.save(player)

        val change = replace(1, with = 9)

        assertEquals(listOf("track:9#a", "track:2#b"), session.read()?.ids)
        assertTrue(change.isCompleted)
    }

    @Test
    fun `a queue that was being restored is changed as soon as it is back`() {
        queue.starting()
        val change = replace(1, with = 9)
        assertFalse(change.isCompleted)

        put("track:2#b", "track:1#a", current = 0)
        queue.started(player)
        settle()

        assertEquals(listOf("track:2#b", "track:9#a"), ids())
        assertTrue(change.isCompleted)
    }

    @Test
    fun `the next one is left alone when the current one is about to end`() {
        assertTrue(isAlmostDone(isPlaying = true, durationMs = 200_000, positionMs = 150_000))
        assertFalse(isAlmostDone(isPlaying = true, durationMs = 200_000, positionMs = 100_000))
        assertFalse("en pausa hay tiempo", isAlmostDone(isPlaying = false, durationMs = 200_000, positionMs = 199_000))
        assertFalse("todavía no se sabe", isAlmostDone(isPlaying = true, durationMs = C.TIME_UNSET, positionMs = 0))
    }

    @Test
    fun `what comes next changes its order in one go, and the rest stays`() {
        put("track:1#a", "track:2#b", "track:3#c", "track:4#d", "track:5#e", current = 1)
        queue.started(player)
        var changes = 0
        player.addListener(
            object : Player.Listener {
                override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                    if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) changes++
                }
            },
        )

        // La que suena (b) y la que ya pasó (a) no se mueven aunque se pidan; la que llegó después (d) queda al final.
        scope.launch { queue.arrange(listOf("track:5#e", "track:2#b", "track:3#c", "track:1#a")) }
        settle()

        assertEquals(listOf("track:1#a", "track:2#b", "track:5#e", "track:3#c", "track:4#d"), ids())
        assertEquals("track:2#b", player.currentMediaItem?.mediaId)
        assertEquals(1, changes)
    }

    private fun put(vararg ids: String, current: Int) {
        player.setMediaItems(ids.map { MediaItem.Builder().setMediaId(it).setUri("file:///nada.mp3").build() }, current, 0)
        settle()
    }

    private fun replace(old: Long, with: Long): Job =
        scope.launch { queue.replace(TrackId(old), testTrack(with).copy(uri = "sonora://youtube/x")) }.also { settle() }

    private fun ids() = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }

    private fun settle() = shadowOf(Looper.getMainLooper()).idle()

    private fun afterTheFade() = shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.MINUTES)
}
