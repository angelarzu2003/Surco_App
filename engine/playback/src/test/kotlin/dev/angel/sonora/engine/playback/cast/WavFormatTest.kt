package dev.angel.sonora.engine.playback.cast

import dev.angel.sonora.core.domain.playback.CastDevice
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WavFormatTest {

    @Test
    fun `the header says pcm 16 bit with the rate, channels and size`() {
        val header = ByteBuffer.wrap(WavFormat.header(rate = 48_000, channels = 2, dataBytes = 1_000)).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(WavFormat.HEADER_BYTES, header.capacity())
        assertEquals("RIFF", String(header.array(), 0, 4, Charsets.US_ASCII))
        assertEquals(36 + 1_000, header.getInt(4))
        assertEquals("WAVE", String(header.array(), 8, 4, Charsets.US_ASCII))
        assertEquals(1, header.getShort(20).toInt())
        assertEquals(2, header.getShort(22).toInt())
        assertEquals(48_000, header.getInt(24))
        assertEquals(48_000 * 2 * 2, header.getInt(28))
        assertEquals(16, header.getShort(34).toInt())
        assertEquals("data", String(header.array(), 36, 4, Charsets.US_ASCII))
        assertEquals(1_000, header.getInt(40))
    }

    @Test
    fun `the size comes from the duration`() {
        // 3 min 30 s, estéreo a 44.1 kHz: ~37 MB.
        assertEquals(210L * 44_100 * 2 * 2, WavFormat.dataBytes(210_000_000, 44_100, 2))
        assertEquals(0L, WavFormat.dataBytes(-5, 44_100, 2))
    }

    @Test
    fun `float samples become 16 bit`() {
        val floats = ByteBuffer.allocate(12).order(ByteOrder.nativeOrder()).apply {
            putFloat(1f)
            putFloat(-1f)
            putFloat(2f)
            flip()
        }
        val out = ByteBuffer.wrap(WavFormat.floatTo16(floats)).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(32_767, out.getShort(0).toInt())
        assertEquals(-32_767, out.getShort(2).toInt())
        assertEquals("se recorta", 32_767, out.getShort(4).toInt())
    }

    @Test
    fun `the xbox and windows get wav, a tv does not`() {
        assertTrue(DlnaCastController.needsWav(CastDevice("1", "Xbox", "Xbox Series X")))
        assertTrue(DlnaCastController.needsWav(CastDevice("2", "Sala", "Xbox One")))
        assertTrue(DlnaCastController.needsWav(CastDevice("3", "PC", "Windows Media Player")))
        assertFalse(DlnaCastController.needsWav(CastDevice("4", "[LG] webOS TV", "LG TV")))
        assertTrue(DlnaCastController.playableMime("audio/mp4"))
        assertFalse(DlnaCastController.playableMime("audio/webm; codecs=opus"))
    }
}
