package dev.angel.sonora.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CodecRequestsTest {
    // Como los da Android: SBC (0), AAC (1), LDAC (4); frecuencias 44.1|48|88.2|96 = 15; bits 16|24|32 = 7; estéreo = 2.
    private val sbc = CodecSetup(type = 0, sampleRates = 3, bits = 1, channels = 3)
    private val aac = CodecSetup(type = 1, sampleRates = 3, bits = 1, channels = 2)
    private val ldac = CodecSetup(type = 4, sampleRates = 15, bits = 7, channels = 2)
    private val usingAac = CodecSetup(type = 1, sampleRates = 1, bits = 1, channels = 2)
    private val ldac96 = CodecSetup(type = 4, sampleRates = 8, bits = 2, channels = 2)
    private val fixed = ldac96.copy(detail = LdacQuality.BEST)

    @Test
    fun `headphones on AAC that can do LDAC are asked for LDAC at 96 kHz, 24 bits and 990 kbps`() {
        val wanted = CodecRequests.choose(usingAac, listOf(sbc, aac, ldac), BluetoothQuality.MAX)
        assertEquals(CodecChoice.Ask(CodecSetup(type = 4, sampleRates = 8, bits = 2, channels = 2, detail = LdacQuality.BEST)), wanted)
    }

    @Test
    fun `LDAC that adapts goes up to 990 kbps, and once there nothing else is asked`() {
        val options = listOf(sbc, aac, ldac)
        assertEquals(CodecChoice.Ask(fixed), CodecRequests.choose(ldac96, options, BluetoothQuality.MAX))
        assertEquals(CodecChoice.Keep, CodecRequests.choose(fixed, options, BluetoothQuality.MAX))
    }

    @Test
    fun `the steady quality lets LDAC adapt, and does not touch one that already does`() {
        val options = listOf(sbc, aac, ldac)
        val adaptive = ldac96.copy(detail = LdacQuality.ADAPTIVE)
        assertEquals(CodecChoice.Keep, CodecRequests.choose(ldac96, options, BluetoothQuality.STEADY))
        assertEquals(CodecChoice.Keep, CodecRequests.choose(adaptive, options, BluetoothQuality.STEADY))
        assertEquals(CodecChoice.Ask(adaptive), CodecRequests.choose(fixed, options, BluetoothQuality.STEADY))
    }

    @Test
    fun `32 bits are not changed to 24, every change cuts the sound for a moment`() {
        assertEquals(CodecChoice.Keep, CodecRequests.choose(fixed.copy(bits = 4), listOf(sbc, ldac), BluetoothQuality.MAX))
    }

    @Test
    fun `nothing is asked without LDAC or aptX HD, or if Android chooses`() {
        assertEquals(CodecChoice.Keep, CodecRequests.choose(usingAac, listOf(sbc, aac), BluetoothQuality.MAX))
        assertEquals(CodecChoice.Keep, CodecRequests.choose(usingAac, listOf(sbc, aac, ldac), BluetoothQuality.SYSTEM))
    }

    @Test
    fun `while the headphones are still negotiating it waits`() {
        assertEquals("falta SBC", CodecChoice.Wait, CodecRequests.choose(usingAac, listOf(aac, ldac), BluetoothQuality.MAX))
        assertEquals("no se sabe cuál usan", CodecChoice.Wait, CodecRequests.choose(null, listOf(sbc, ldac), BluetoothQuality.MAX))
    }

    @Test
    fun `a codec Surco does not know is left alone, it may be better`() {
        val lhdc = CodecSetup(type = 11, sampleRates = 8, bits = 2, channels = 2)
        assertEquals(CodecChoice.Keep, CodecRequests.choose(lhdc, listOf(sbc, aac, ldac, lhdc), BluetoothQuality.MAX))
    }

    @Test
    fun `aptX HD has no fixed quality and is asked at its highest rate`() {
        val aptxHd = CodecSetup(type = 3, sampleRates = 3, bits = 2, channels = 3)
        val best = CodecSetup(type = 3, sampleRates = 2, bits = 2, channels = 2)
        assertEquals(CodecChoice.Ask(best), CodecRequests.choose(usingAac, listOf(sbc, aac, aptxHd), BluetoothQuality.MAX))
        assertEquals(CodecChoice.Keep, CodecRequests.choose(best, listOf(sbc, aptxHd), BluetoothQuality.MAX))
    }

    @Test
    fun `LDAC never goes down to aptX HD`() {
        val aptxHd = CodecSetup(type = 3, sampleRates = 3, bits = 2, channels = 2)
        assertEquals(CodecChoice.Keep, CodecRequests.choose(ldac96, listOf(sbc, aptxHd), BluetoothQuality.MAX))
    }

    @Test
    fun `the kbps of LDAC depend on the sample rate`() {
        assertEquals(990, LdacQuality.kbps(LdacQuality.BEST, 96_000))
        assertEquals(909, LdacQuality.kbps(LdacQuality.BEST, 44_100))
        assertEquals(909, LdacQuality.kbps(LdacQuality.BEST, 88_200))
        assertNull("se adapta", LdacQuality.kbps(LdacQuality.ADAPTIVE, 96_000))
        assertNull("de fábrica también", LdacQuality.kbps(0, 96_000))
        assertEquals(BluetoothCodec(BluetoothCodecKind.LDAC, 96_000, 24, 990), fixed.toCodec())
    }
}
