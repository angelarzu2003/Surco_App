package dev.angel.sonora.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReplayGainTest {

    @Test
    fun `reads replaygain track gain in any case and with comma decimals`() {
        assertEquals(-7.53f, ReplayGain.parse("REPLAYGAIN_TRACK_GAIN", "-7.53 dB")!!, 0.001f)
        assertEquals(2.1f, ReplayGain.parse("replaygain_track_gain", "+2,10 dB")!!, 0.001f)
    }

    @Test
    fun `converts opus R128 gain to the replaygain reference`() {
        // -1280 / 256 = -5 dB respecto a -23 LUFS → 0 dB en la referencia de ReplayGain.
        assertEquals(0f, ReplayGain.parse("R128_TRACK_GAIN", "-1280")!!, 0.001f)
    }

    @Test
    fun `ignores other tags and garbage`() {
        assertNull(ReplayGain.parse("REPLAYGAIN_ALBUM_PEAK", "0.98"))
        assertNull(ReplayGain.parse("REPLAYGAIN_TRACK_GAIN", "loud"))
    }

    @Test
    fun `extreme values are clamped`() {
        assertEquals(ReplayGain.MIN_DB, ReplayGain.clamp(-40f))
        assertEquals(ReplayGain.MAX_DB, ReplayGain.clamp(20f))
    }

    @Test
    fun `tags and measured loudness aim at the same minus 14 LUFS`() {
        // Una etiqueta de −6 dB (la canción mide −12 LUFS con referencia −18) y la misma canción medida dan lo mismo.
        assertEquals(-2f, ReplayGain.fromTag(-6f), 1e-4f)
        assertEquals(-2f, ReplayGain.fromLoudness(-12f), 1e-4f)
        assertEquals(ReplayGain.MAX_DB, ReplayGain.fromLoudness(-40f), 1e-4f)
    }
}
