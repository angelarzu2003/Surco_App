package dev.angel.sonora.engine.streaming.download

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioContentTest {

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    @Test
    fun `real audio containers are accepted`() {
        listOf(
            "ID3".encodeToByteArray() + bytes(4, 0, 0, 0, 0, 0x23, 0x54, 0x53, 0x53, 0x45),
            bytes(0xFF, 0xFB, 0x90, 0x64, 0, 0, 0, 0, 0, 0, 0, 0),
            "fLaC".encodeToByteArray() + bytes(0, 0, 0, 0x22, 0x10, 0, 0x10, 0),
            "OggS".encodeToByteArray() + bytes(0, 2, 0, 0, 0, 0, 0, 0),
            "RIFF".encodeToByteArray() + bytes(0x24, 8, 0, 0) + "WAVE".encodeToByteArray(),
            bytes(0, 0, 0, 0x18) + "ftypdash".encodeToByteArray(),
            bytes(0x1A, 0x45, 0xDF, 0xA3, 0x9F, 0x42, 0x86, 0x81),
        ).forEach { assertFalse(it.decodeToString(), AudioContent.isClearlyNotAudio(it)) }
    }

    @Test
    fun `tags made of plain text are still audio`() {
        assertFalse(AudioContent.isClearlyNotAudio("ID3 plain text tag..".encodeToByteArray()))
        assertFalse(AudioContent.isClearlyNotAudio("OggS plain text head".encodeToByteArray()))
    }

    @Test
    fun `an mp3 that starts with unknown binary bytes is not rejected`() {
        assertFalse(AudioContent.isClearlyNotAudio(bytes(0, 0, 0, 0, 0, 0, 0, 0, 0xFF, 0xFB, 0x90, 0x64)))
    }

    @Test
    fun `pages, data and programs are rejected`() {
        listOf("<!DOCTYPE html><html>", """{"error":"blocked"}""", "<?xml version=\"1.0\"?>", "%PDF-1.7", "\n\n  <html lang=es>").forEach {
            assertTrue(it, AudioContent.isClearlyNotAudio(it.encodeToByteArray()))
        }
        assertTrue(AudioContent.isClearlyNotAudio("PK".encodeToByteArray() + bytes(3, 4, 0x14, 0, 0, 0)))
        assertTrue(AudioContent.isClearlyNotAudio(bytes(0x7F, 0x45, 0x4C, 0x46, 2, 1, 1, 0)))
    }

    @Test
    fun `a file far too small for its duration is rejected`() {
        val threeMinutes = 180_000L
        assertTrue("un fragmento de 500 KB", AudioContent.isTooSmall(500_000, 3L * threeMinutes))
        assertFalse("Opus a 48 kbps", AudioContent.isTooSmall(1_080_000, threeMinutes))
        assertFalse("sin duración conocida", AudioContent.isTooSmall(1_000, 0))
        assertFalse("un fragmento corto no se juzga", AudioContent.isTooSmall(1_000, 20_000))
    }
}
