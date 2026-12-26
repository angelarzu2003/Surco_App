package dev.angel.sonora.engine.playback.route

import dev.angel.sonora.core.domain.model.CodecChoice
import dev.angel.sonora.core.domain.model.CodecSetup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CodecAsksTest {
    private val asks = CodecAsks()
    private val ldac = CodecSetup(type = 4, sampleRates = 8, bits = 2, channels = 2, detail = 1000)
    private val ask = CodecChoice.Ask(ldac)

    @Test
    fun `the best codec is asked once, however many times the headphones report`() {
        assertEquals(ldac, asks.next("sony", ask))
        assertNull("todavía no cambia", asks.next("sony", ask))
        assertNull(asks.next("sony", CodecChoice.Keep))
        assertNull("lo cambió el usuario: se respeta", asks.next("sony", ask))
    }

    @Test
    fun `while they negotiate nothing is decided, so it is asked when they are ready`() {
        assertNull(asks.next("sony", CodecChoice.Wait))
        assertEquals(ldac, asks.next("sony", ask))
    }

    @Test
    fun `it is asked again when they come back, because Android forgets it`() {
        asks.next("sony", ask)
        asks.next("sony", CodecChoice.Keep)
        asks.onlyConnected(emptySet())
        assertEquals(ldac, asks.next("sony", ask))
    }

    @Test
    fun `headphones that ignored it are not cut again on every connection`() {
        asks.next("otros", ask)
        asks.onlyConnected(emptySet())
        assertNull(asks.next("otros", ask))
        asks.startOver()
        assertEquals("el usuario lo pidió", ldac, asks.next("otros", ask))
    }

    @Test
    fun `the ones that stay connected are left as they are`() {
        asks.next("sony", ask)
        asks.next("sony", CodecChoice.Keep)
        asks.onlyConnected(setOf("sony"))
        assertNull(asks.next("sony", ask))
    }
}
