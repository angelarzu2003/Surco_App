package dev.angel.sonora.engine.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackEndTest {
    private var now = 0L
    private val end = TrackEnd { now }
    private val duration = 200_000L

    /** Una consulta por segundo durante [seconds] con el aparato en [transport] y la posición que dé [position]. */
    private fun play(seconds: Int, transport: String = TrackEnd.PLAYING, position: (Long) -> Long) {
        repeat(seconds) {
            now += 1_000
            end.observe(transport, position(now), duration)
        }
    }

    @Test
    fun `a device that says its position ends where it says`() {
        play(195) { it }
        end.observe("STOPPED", 0, duration)

        assertTrue(end.atEnd(duration))
    }

    @Test
    fun `a song stopped halfway is not the end`() {
        play(60) { it }
        end.observe("STOPPED", 0, duration)

        assertFalse(end.atEnd(duration))
    }

    @Test
    fun `a device that always says 0 00 still reaches the end by the time it has been playing`() {
        // La Xbox con algunos WAV: "sonando" pero la posición siempre en 0.
        play(196) { 0 }
        assertEquals(195_000L, end.progressMs)
        end.observe("STOPPED", 0, duration)

        assertTrue("antes se tomaba como detenida a mitad y no seguía la siguiente", end.atEnd(duration))
    }

    @Test
    fun `a device that starts the same song again by itself is caught`() {
        play(196) { it }
        assertFalse(end.overran)
        // Vuelve a 0:01 sin detenerse: la empezó de nuevo sola.
        now += 1_000
        end.observe(TrackEnd.PLAYING, 1_000, duration)

        assertTrue(end.overran)
        assertTrue(end.atEnd(duration))
    }

    @Test
    fun `going back to the start in the middle of the song is not a restart`() {
        play(100) { it }
        now += 1_000
        end.observe(TrackEnd.PLAYING, 1_000, duration)

        assertFalse(end.overran)
    }

    @Test
    fun `a device frozen at the end while still playing is done`() {
        play(198) { it }
        play(TrackEnd.FROZEN_POLLS) { 198_000 }

        assertTrue(end.overran)
    }

    @Test
    fun `a device that never says its position and keeps playing past the end is done`() {
        play(205) { 0 }
        assertFalse(end.overran)
        play(2) { 0 }

        assertTrue(end.overran)
    }

    @Test
    fun `a device that stays paused at the end has finished`() {
        play(194) { it }
        end.observe(TrackEnd.PAUSED, 194_000, duration)

        assertTrue(end.atEnd(duration))
    }

    @Test
    fun `time with the phone asleep is not counted whole`() {
        play(10) { 0 }
        now += 60_000
        end.observe(TrackEnd.PLAYING, 0, duration)

        // La primera consulta solo marca el comienzo: 9 s contados, más 3 s como mucho por el salto.
        assertEquals(9_000L + TrackEnd.MAX_STEP_MS, end.progressMs)
    }

    @Test
    fun `seeking from the phone moves the count`() {
        play(10) { 0 }
        end.seeked(195_000)
        end.observe("STOPPED", 0, duration)

        assertTrue(end.atEnd(duration))
    }
}
