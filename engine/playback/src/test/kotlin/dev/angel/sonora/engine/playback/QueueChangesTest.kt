package dev.angel.sonora.engine.playback

import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class QueueChangesTest {
    private val player = ExoPlayer.Builder(ApplicationProvider.getApplicationContext()).build()
    private val changes = QueueChanges().also(player::addListener)

    @After
    fun release() = player.release()

    private fun item(id: String) = MediaItem.Builder().setMediaId(id).setUri("file:///nada/$id.mp3").build()

    private fun settle() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun `adding, moving and removing songs count as a queue change`() {
        player.setMediaItems(listOf(item("a"), item("b"), item("c")))
        settle()
        assertTrue(changes.consume())

        player.addMediaItem(item("d"))
        settle()
        assertTrue(changes.consume())

        player.moveMediaItem(0, 2)
        settle()
        assertTrue(changes.consume())

        player.removeMediaItem(1)
        settle()
        assertTrue(changes.consume())
    }

    @Test
    fun `nothing new means no rebuild, and a source update is not a queue change`() {
        player.setMediaItems(listOf(item("a")))
        settle()
        assertTrue(changes.consume())
        assertFalse(changes.consume())

        player.playWhenReady = false
        settle()
        assertFalse(changes.consume())

        changes.onTimelineChanged(Timeline.EMPTY, Player.TIMELINE_CHANGE_REASON_SOURCE_UPDATE)
        assertFalse(changes.consume())
    }
}
