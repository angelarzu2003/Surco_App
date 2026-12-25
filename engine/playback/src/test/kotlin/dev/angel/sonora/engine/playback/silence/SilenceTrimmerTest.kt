package dev.angel.sonora.engine.playback.silence

import dev.angel.sonora.engine.playback.silence.SilenceTrimmer.Verdict
import org.junit.Assert.assertEquals
import org.junit.Test

class SilenceTrimmerTest {
    private val trimmer = SilenceTrimmer()

    /** Trozos de 100 ms seguidos, desde [at]. */
    private var at = 0L

    private fun feed(count: Int, silent: Boolean, delayFrames: Int = 0) = List(count) {
        trimmer.onBuffer(at, FRAMES, RATE, silent, delayFrames).also { at += 100_000 }
    }

    private fun sound(count: Int = 1) = feed(count, silent = false)

    private fun silence(count: Int) = feed(count, silent = true)

    private fun drops(count: Int) = List(count) { Verdict.DROP }

    private fun plays(count: Int) = List(count) { Verdict.PLAY }

    @Test
    fun `the silence before the first note is skipped`() {
        assertEquals(drops(30), silence(30))
        assertEquals(listOf(Verdict.JUMP, Verdict.PLAY, Verdict.PLAY), sound(3))
    }

    @Test
    fun `a song without silence sounds whole`() {
        assertEquals(plays(50), sound(50))
    }

    @Test
    fun `at the end half a second is kept and the rest never sounds`() {
        sound(10)
        assertEquals(plays(5) + drops(40), silence(45))
        // La siguiente canción empieza de cero, sin reponer nada.
        trimmer.reset()
        at = 0
        assertEquals(plays(2), sound(2))
        assertEquals(0, trimmer.heldFrames)
    }

    @Test
    fun `a pause inside the song is given back whole`() {
        sound(10)
        assertEquals(plays(5) + drops(15), silence(20))
        assertEquals(listOf(Verdict.RESTORE), sound())
        assertEquals("los 1,5 s apartados", 15L * FRAMES, trimmer.heldFrames)
        assertEquals(plays(3), sound(3))
        assertEquals(0, trimmer.heldFrames)
    }

    @Test
    fun `each pause gives back only its own silence`() {
        sound(1)
        silence(10)
        sound(1)
        silence(7)
        assertEquals(listOf(Verdict.RESTORE), sound())
        assertEquals(2L * FRAMES, trimmer.heldFrames)
    }

    @Test
    fun `minutes of silence before a hidden track are skipped`() {
        sound(10)
        silence(3_000)
        assertEquals(listOf(Verdict.JUMP, Verdict.PLAY), sound(2))
        assertEquals(0, trimmer.heldFrames)
    }

    @Test
    fun `starting in the middle of a quiet part does not jump`() {
        at = 60_000_000
        assertEquals(plays(5) + drops(5), silence(10))
        assertEquals(listOf(Verdict.RESTORE), sound())
    }

    @Test
    fun `the empty frames of the format are delivered, so the player does not discount them from the first note`() {
        assertEquals(plays(2) + drops(8), feed(10, silent = true, delayFrames = FRAMES + 1))
        assertEquals(listOf(Verdict.JUMP), sound())
    }

    private companion object {
        const val RATE = 44_100
        const val FRAMES = 4_410
    }
}
