package dev.angel.sonora.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** El resaltado de la letra corre con este reloj entre dos avisos del reproductor. */
class SongClockTest {
    private val clock = SongClock()

    private fun ms(value: Long) = value * 1_000_000

    @Test
    fun `it moves on its own between two notices, at the speed of the song`() {
        clock.run(playing = true, speed = 1.5f, nowNs = 0)
        clock.sync(10_000, 0)
        assertEquals(10_150L, clock.at(ms(100)))
    }

    @Test
    fun `it stays still while paused`() {
        clock.run(playing = true, speed = 1f, nowNs = 0)
        clock.sync(10_000, 0)
        clock.run(playing = false, speed = 1f, nowNs = ms(200))
        assertEquals(10_200L, clock.at(ms(5_000)))
    }

    @Test
    fun `a small correction never moves it back, and a jump is immediate`() {
        clock.run(playing = true, speed = 1f, nowNs = 0)
        clock.sync(10_000, 0)
        val before = clock.at(ms(500))
        clock.sync(10_440, ms(500))
        assertTrue(clock.at(ms(500)) >= before)
        clock.sync(3_000, ms(600))
        assertEquals("también hacia atrás", 3_000L, clock.at(ms(600)))
    }
}
