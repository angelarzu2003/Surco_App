package dev.angel.sonora.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadphonesTest {
    private fun headphones(inUse: BluetoothCodec?, vararg capabilities: BluetoothCodec) =
        Headphones("id", "Audífonos", inUse, capabilities.toList(), seenAtMs = 0)

    @Test
    fun `the codec in use has one flag and capabilities several, the highest wins`() {
        // BluetoothCodecConfig: LDAC (4), 96 kHz (8) y 24 bits (2) en uso.
        assertEquals(BluetoothCodec(BluetoothCodecKind.LDAC, 96_000, 24), BluetoothCodecFlags.codec(4, 8, 2))
        // Lo que soporta: 44.1 + 48 + 88.2 + 96 kHz (1|2|4|8) y 16 + 24 + 32 bits (1|2|4).
        assertEquals(BluetoothCodec(BluetoothCodecKind.LDAC, 96_000, 32), BluetoothCodecFlags.codec(4, 15, 7))
        assertEquals(BluetoothCodec(BluetoothCodecKind.SBC, 44_100, 16), BluetoothCodecFlags.codec(0, 1, 1))
    }

    @Test
    fun `an unknown codec or empty flags are not invented`() {
        assertNull(BluetoothCodecFlags.codec(1_000_000, 1, 1))
        assertEquals(BluetoothCodec(BluetoothCodecKind.AAC, null, null), BluetoothCodecFlags.codec(1, 0, 0))
    }

    @Test
    fun `capabilities keep one entry per codec, best first`() {
        val list = BluetoothCodecFlags.capabilities(
            listOf(
                BluetoothCodec(BluetoothCodecKind.SBC, 48_000, 16),
                BluetoothCodec(BluetoothCodecKind.LDAC, 48_000, 24),
                BluetoothCodec(BluetoothCodecKind.AAC, 44_100, 16),
                BluetoothCodec(BluetoothCodecKind.LDAC, 96_000, 24),
            ),
        )
        assertEquals(listOf(BluetoothCodecKind.LDAC, BluetoothCodecKind.AAC, BluetoothCodecKind.SBC), list.map { it.kind })
        assertEquals(96_000, list.first().sampleRateHz)
    }

    @Test
    fun `headphones that support LDAC but use AAC are below their best`() {
        val aac = BluetoothCodec(BluetoothCodecKind.AAC, 44_100, 16)
        val ldac = BluetoothCodec(BluetoothCodecKind.LDAC, 96_000, 24)
        val h = headphones(inUse = aac, ldac, aac)
        assertEquals(ldac, h.best)
        assertTrue(h.belowBest)
    }

    @Test
    fun `using the best codec is not a warning, and nothing known means nothing claimed`() {
        val aac = BluetoothCodec(BluetoothCodecKind.AAC, 44_100, 16)
        assertFalse(headphones(inUse = aac, aac, BluetoothCodec(BluetoothCodecKind.SBC)).belowBest)
        val unknown = headphones(inUse = null)
        assertNull(unknown.best)
        assertFalse(unknown.belowBest)
        assertFalse(unknown.known)
    }

    @Test
    fun `the best codec is the in-use one when Android sent no capabilities`() {
        val aptx = BluetoothCodec(BluetoothCodecKind.APTX_HD, 48_000, 24)
        assertEquals(aptx, headphones(inUse = aptx).best)
    }
}
