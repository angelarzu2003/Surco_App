package dev.angel.sonora.engine.playback.crossfade

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrossfadePolicyTest {

    private fun start(
        crossfadeMs: Long = 6_000,
        isPlaying: Boolean = true,
        durationMs: Long = 200_000,
        positionMs: Long = 195_000,
        hasNext: Boolean = true,
        repeatOne: Boolean = false,
    ) = CrossfadePolicy.shouldStart(crossfadeMs, isPlaying, durationMs, positionMs, hasNext, repeatOne)

    @Test
    fun `starts inside the last crossfade seconds`() {
        assertTrue(start(positionMs = 194_000))
        assertTrue(start(positionMs = 199_999))
    }

    @Test
    fun `does not start too early or after the end`() {
        assertFalse(start(positionMs = 193_999))
        assertFalse(start(positionMs = 200_000))
    }

    @Test
    fun `disabled when off, paused, last song or repeat one`() {
        assertFalse(start(crossfadeMs = 0))
        assertFalse(start(isPlaying = false))
        assertFalse(start(hasNext = false))
        assertFalse(start(repeatOne = true))
    }

    @Test
    fun `short songs and unknown duration are never mixed`() {
        assertFalse(start(durationMs = 11_000, positionMs = 6_000))
        assertFalse(start(durationMs = 0, positionMs = 0))
        assertFalse(start(durationMs = -9_223_372_036_854_775_807L, positionMs = 0))
    }

    @Test
    fun `it only checks when a mix is possible, and more often as it gets close`() {
        assertEquals(null, CrossfadePolicy.nextCheckMs(null, 0, 1f, isPlaying = true))
        assertEquals(null, CrossfadePolicy.nextCheckMs(170_000, 0, 1f, isPlaying = false))
        assertEquals(5_000L, CrossfadePolicy.nextCheckMs(170_000, 0, 1f, isPlaying = true))
        assertEquals(2_000L, CrossfadePolicy.nextCheckMs(170_000, 166_000, 1f, isPlaying = true))
        assertEquals("al doble de velocidad llega antes", 1_000L, CrossfadePolicy.nextCheckMs(170_000, 166_000, 2f, isPlaying = true))
        assertEquals(200L, CrossfadePolicy.nextCheckMs(170_000, 170_500, 1f, isPlaying = true))
    }

    @Test
    fun `the mix starts before the end only when there is a next song`() {
        assertEquals(174_000L, CrossfadePolicy.startAt(6_000, 180_000, hasNext = true, repeatOne = false))
        assertEquals(null, CrossfadePolicy.startAt(6_000, 180_000, hasNext = false, repeatOne = false))
        assertEquals(null, CrossfadePolicy.startAt(6_000, 180_000, hasNext = true, repeatOne = true))
        assertEquals(null, CrossfadePolicy.startAt(0, 180_000, hasNext = true, repeatOne = false))
        assertEquals(null, CrossfadePolicy.startAt(6_000, 11_000, hasNext = true, repeatOne = false))
    }

    @Test
    fun `constant power curves keep the total energy`() {
        for (i in 0..10) {
            val t = i / 10f
            val energy = CrossfadePolicy.fadeIn(t).let { it * it } + CrossfadePolicy.fadeOut(t).let { it * it }
            assertEquals(1f, energy, 1e-5f)
        }
        assertEquals(0f, CrossfadePolicy.fadeIn(0f), 1e-6f)
        assertEquals(1f, CrossfadePolicy.fadeIn(1f), 1e-6f)
        assertEquals(1f, CrossfadePolicy.fadeOut(0f), 1e-6f)
        assertEquals(0f, CrossfadePolicy.fadeOut(1f), 1e-6f)
    }
}
