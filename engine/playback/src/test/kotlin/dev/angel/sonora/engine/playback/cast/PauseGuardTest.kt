package dev.angel.sonora.engine.playback.cast

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PauseGuardTest {

    @Test
    fun `a slow device is asked to pause again, but not forever`() {
        val guard = PauseGuard().apply { asked(play = false) }
        repeat(3) { assertTrue(guard.shouldRepeat()) }
        assertFalse(guard.shouldRepeat())
    }

    @Test
    fun `once it paused, playing again means it was resumed on the device`() {
        val guard = PauseGuard().apply {
            asked(play = false)
            confirmed()
        }
        assertFalse(guard.shouldRepeat())
    }

    @Test
    fun `after asking to play there is nothing to repeat`() {
        val guard = PauseGuard().apply {
            asked(play = false)
            asked(play = true)
        }
        assertFalse(guard.shouldRepeat())
    }
}
