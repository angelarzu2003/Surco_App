package dev.angel.sonora.engine.playback

import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayButtonTest {

    private fun press(state: Int, isPlaying: Boolean = false, playWhenReady: Boolean = false, hasNext: Boolean = true) =
        PlayButton.of(isPlaying, playWhenReady, state, hasNext)

    @Test
    fun `it pauses while the song is still loading`() {
        assertEquals(PlayButton.PAUSE, press(Player.STATE_BUFFERING, playWhenReady = true))
        assertEquals(PlayButton.PLAY, press(Player.STATE_BUFFERING, playWhenReady = false))
        assertEquals(PlayButton.PAUSE, press(Player.STATE_READY, isPlaying = true, playWhenReady = true))
    }

    @Test
    fun `after an error it prepares again`() {
        assertEquals(PlayButton.PREPARE, press(Player.STATE_IDLE, playWhenReady = true))
    }

    @Test
    fun `at the end it continues with the songs added later, or restarts`() {
        assertEquals(PlayButton.CONTINUE, press(Player.STATE_ENDED, playWhenReady = true, hasNext = true))
        assertEquals(PlayButton.RESTART, press(Player.STATE_ENDED, playWhenReady = true, hasNext = false))
    }
}
