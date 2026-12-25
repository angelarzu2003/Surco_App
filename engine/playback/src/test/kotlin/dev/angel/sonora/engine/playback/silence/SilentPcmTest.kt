package dev.angel.sonora.engine.playback.silence

import androidx.media3.common.C
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SilentPcmTest {
    private fun pcm(bytes: Int, fill: ByteBuffer.() -> Unit): ByteBuffer =
        ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder()).apply(fill).apply { flip() }

    private fun shorts(vararg samples: Int) = pcm(samples.size * 2) { samples.forEach { putShort(it.toShort()) } }

    private fun floats(vararg samples: Float) = pcm(samples.size * 4) { samples.forEach { putFloat(it) } }

    private fun ints24(vararg samples: Int) = pcm(samples.size * 3) {
        samples.forEach { sample -> repeat(3) { put((sample shr (8 * it)).toByte()) } }
    }

    @Test
    fun `below 60 dB is silence in every format`() {
        assertTrue(SilentPcm.isSilent(shorts(0, 5, -20, 32), C.ENCODING_PCM_16BIT))
        assertFalse(SilentPcm.isSilent(shorts(0, 5, -40, 0), C.ENCODING_PCM_16BIT))
        assertFalse("el más negativo no se desborda", SilentPcm.isSilent(shorts(0, Short.MIN_VALUE.toInt()), C.ENCODING_PCM_16BIT))

        assertTrue(SilentPcm.isSilent(floats(0f, 0.0009f, -0.0009f), C.ENCODING_PCM_FLOAT))
        assertFalse(SilentPcm.isSilent(floats(0f, -0.002f), C.ENCODING_PCM_FLOAT))

        assertTrue(SilentPcm.isSilent(ints24(0, 8_000, -8_000), C.ENCODING_PCM_24BIT))
        assertFalse(SilentPcm.isSilent(ints24(0, -9_000), C.ENCODING_PCM_24BIT))

        assertTrue(SilentPcm.isSilent(pcm(8) { putInt(2_000_000).putInt(-2_000_000) }, C.ENCODING_PCM_32BIT))
        assertFalse(SilentPcm.isSilent(pcm(8) { putInt(0).putInt(Int.MIN_VALUE) }, C.ENCODING_PCM_32BIT))
    }

    @Test
    fun `only the part that is going to sound counts, and the buffer is left as it was`() {
        val buffer = shorts(20_000, 0, 0, 20_000)
        buffer.position(2).limit(6)
        assertTrue(SilentPcm.isSilent(buffer, C.ENCODING_PCM_16BIT))
        assertEquals(2, buffer.position())
        assertEquals(6, buffer.limit())
    }

    /** Con otro orden de bytes, Media3 paraba la canción al reponer una pausa (visto en el emulador el 25/12). */
    @Test
    fun `the silence that is given back is what the player accepts`() {
        val silence = SilentPcm.silence(16)
        assertEquals(ByteOrder.LITTLE_ENDIAN, silence.order())
        assertTrue(silence.isDirect)
        assertEquals(16, silence.remaining())
        assertTrue(SilentPcm.isSilent(silence, C.ENCODING_PCM_16BIT))
    }

    @Test
    fun `an unknown format or an empty buffer is never taken for silence`() {
        assertFalse(SilentPcm.isSilent(shorts(0, 0), C.ENCODING_AC3))
        assertFalse(SilentPcm.isSilent(shorts(), C.ENCODING_PCM_16BIT))
    }
}
