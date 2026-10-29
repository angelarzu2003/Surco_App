package dev.angel.sonora.engine.playback.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UsltTest {

    private fun frame(encoding: Int, descriptor: ByteArray, text: ByteArray) =
        byteArrayOf(encoding.toByte()) + "spa".toByteArray(Charsets.ISO_8859_1) + descriptor + text

    @Test
    fun `utf8 lyrics after an empty descriptor`() {
        val data = frame(3, byteArrayOf(0), "[00:01.00]Luz de neón".toByteArray(Charsets.UTF_8))
        assertEquals("[00:01.00]Luz de neón", Uslt.decode(data))
    }

    @Test
    fun `latin1 lyrics after a named descriptor`() {
        val data = frame(0, "letra".toByteArray(Charsets.ISO_8859_1) + 0, "Canción".toByteArray(Charsets.ISO_8859_1))
        assertEquals("Canción", Uslt.decode(data))
    }

    @Test
    fun `utf16 lyrics with byte order mark`() {
        val data = frame(1, "d".toByteArray(Charsets.UTF_16) + byteArrayOf(0, 0), "Marea alta".toByteArray(Charsets.UTF_16))
        assertEquals("Marea alta", Uslt.decode(data))
    }

    @Test
    fun `truncated or unknown frames are ignored`() {
        assertNull(Uslt.decode(byteArrayOf(3, 's'.code.toByte())))
        assertNull(Uslt.decode(frame(9, byteArrayOf(0), "x".toByteArray())))
    }
}
