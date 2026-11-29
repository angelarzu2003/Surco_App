package dev.angel.sonora.engine.video.cast

import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TsMuxerTest {

    @Test
    fun `every packet is 188 bytes and starts with the sync byte`() {
        val out = ByteArrayOutputStream()
        val muxer = TsMuxer(out)
        muxer.writeTables()
        val sps = byteArrayOf(0, 0, 0, 1, 0x67, 1, 2, 3, 0, 0, 0, 1, 0x68, 4)
        val keyFrame = byteArrayOf(0, 0, 0, 1, 0x65) + ByteArray(1_000) { 7 }
        muxer.writeVideo(pts90 = 93_000, dts90 = 90_000, annexB = keyFrame, key = true, spsPps = sps)
        muxer.writeVideo(pts90 = 99_000, dts90 = 93_000, annexB = byteArrayOf(0, 0, 0, 1, 0x41, 9), key = false, spsPps = sps)
        val config = byteArrayOf(0x12, 0x10) // AAC LC, 44.1 kHz, estéreo
        muxer.writeAudio(90_000, TsMuxer.adts(config, 300) + ByteArray(300))
        val bytes = out.toByteArray()
        assertEquals(0, bytes.size % TsMuxer.PACKET_BYTES)
        for (i in bytes.indices step TsMuxer.PACKET_BYTES) assertEquals(0x47.toByte(), bytes[i])
        assertTrue("más de las dos tablas", bytes.size > 2 * TsMuxer.PACKET_BYTES)
    }

    @Test
    fun `table checksum is crc32 mpeg2`() {
        // Valor de referencia de CRC-32/MPEG-2 para "123456789".
        assertEquals(0x0376E6E7, TsMuxer.crc32("123456789".toByteArray()))
    }

    @Test
    fun `adts header says lc, 44100 and stereo with the frame length`() {
        val header = TsMuxer.adts(byteArrayOf(0x12, 0x10), frameBytes = 300)
        assertEquals(TsMuxer.ADTS_BYTES, header.size)
        assertEquals(0xFF.toByte(), header[0])
        assertEquals(0xF1.toByte(), header[1])
        // perfil LC (1), frecuencia 44.1 kHz (índice 4), canales 2.
        assertEquals(0x50.toByte(), header[2])
        val length = ((header[3].toInt() and 0x03) shl 11) or ((header[4].toInt() and 0xFF) shl 3) or ((header[5].toInt() and 0xFF) shr 5)
        assertEquals(307, length)
    }

    @Test
    fun `length prefixed frames become annex b`() {
        val avcc = byteArrayOf(0, 0, 0, 2, 0x65, 1, 0, 0, 0, 1, 0x41)
        assertArrayEquals(byteArrayOf(0, 0, 0, 1, 0x65, 1, 0, 0, 0, 1, 0x41), TsMuxer.toAnnexB(avcc))
        val annexB = byteArrayOf(0, 0, 0, 1, 0x65, 1)
        assertArrayEquals(annexB, TsMuxer.toAnnexB(annexB))
    }
}
