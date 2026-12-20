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

    @Test
    fun `title, artist and album go inside the wav for the xbox screen`() {
        val header = WavFormat.header(44_100, 2, dataBytes = 100, tags = WavFormat.Tags("Starboy", "The Weeknd", ""))
        val text = String(header, Charsets.UTF_8)
        assertTrue("LIST" in text && "INFO" in text && "INAM" in text && "Starboy" in text && "IART" in text)
        assertFalse("sin álbum no va IPRD", "IPRD" in text)
        assertEquals("data", String(header, header.size - 8, 4, Charsets.US_ASCII))
        val riff = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).getInt(4)
        assertEquals(header.size - 8 + 100, riff)
        assertEquals("cada trozo de largo par", 0, (header.size - WavFormat.HEADER_BYTES) % 2)
    }

    @Test
    fun `the cover goes inside the wav as an id3 tag, before the audio`() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 0xFF.toByte(), 0xD9.toByte())
        val tags = WavFormat.Tags("ブルーチーズ - Blue Cheese", "Mulasaki Ima", "", cover = jpeg)
        val header = WavFormat.header(48_000, 2, dataBytes = 100, tags = tags)
        val ascii = String(header, Charsets.ISO_8859_1)
        val chunk = ascii.indexOf("id3 ")
        assertTrue("trozo id3 antes de data", chunk in 0 until ascii.indexOf("data"))
        val size = ByteBuffer.wrap(header, chunk + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
        assertEquals("ID3", ascii.substring(chunk + 8, chunk + 11))
        assertEquals("versión 2.3", 3, header[chunk + 11].toInt())
        assertTrue("APIC" in ascii && "image/jpeg" in ascii)
        // La imagen va entera, al final de la etiqueta.
        val tagEnd = chunk + 8 + size
        assertTrue(header.copyOfRange(tagEnd - jpeg.size, tagEnd).contentEquals(jpeg))
        // Título japonés en UTF-16 con marca de orden.
        val title = "ブルーチーズ".toByteArray(Charsets.UTF_16LE)
        assertTrue(ascii.contains(String(title, Charsets.ISO_8859_1)))
        val riff = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).getInt(4)
        assertEquals(header.size - 8 + 100, riff)
        assertEquals("cada trozo de largo par", 0, (header.size - WavFormat.HEADER_BYTES) % 2)
        assertFalse("sin portada no va", "id3 " in String(WavFormat.header(48_000, 2, 100, WavFormat.Tags("a", "b")), Charsets.ISO_8859_1))
    }

    @Test
    fun `the device can ask for a moment of the video`() {
        assertEquals(0L, CastServer.parseNpt(null))
        assertEquals(12_500L, CastServer.parseNpt("npt=12.5-"))
        assertEquals(62_500L, CastServer.parseNpt("npt=00:01:02.5-"))
    }
}
