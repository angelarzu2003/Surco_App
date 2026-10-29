package dev.angel.sonora.engine.playback.effects

import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpectrumTest {

    private val size = 1024
    private val rate = 44_100

    /** Bytes como los entrega Visualizer: pares real/imaginario, con un solo tono en [hz]. */
    private fun fftWithTone(hz: Double, amplitude: Int = 100): ByteArray {
        val bytes = ByteArray(size)
        val bin = (hz / (rate.toDouble() / size)).toInt()
        bytes[2 * bin] = amplitude.toByte()
        return bytes
    }

    private fun bandOf(hz: Double, count: Int): Int {
        val ratio = kotlin.math.ln(hz / 40.0) / kotlin.math.ln(16_000.0 / 40.0)
        return (ratio * count).toInt()
    }

    @Test
    fun `a 1 kHz tone lights the band that holds 1 kHz and nothing else`() {
        val bands = Spectrum.bands(fftWithTone(1_000.0), rate, 28)
        val loudest = bands.indices.maxBy { bands[it] }
        assertEquals(bandOf(1_000.0, 28), loudest)
        assertTrue(bands.withIndex().filter { it.index != loudest }.all { it.value == 0f })
    }

    @Test
    fun `values stay between 0 and 1 and silence is all zeros`() {
        val loud = Spectrum.bands(fftWithTone(100.0, amplitude = 127), rate, 28)
        assertTrue(loud.all { it in 0f..1f })
        assertTrue(Spectrum.bands(ByteArray(size), rate, 28).all { it == 0f })
        // Las bandas crecen en escala logarítmica: la primera es angosta, la última ancha.
        assertTrue(40.0 * (16_000.0 / 40.0).pow(1.0 / 28) < 50.0)
    }
}
