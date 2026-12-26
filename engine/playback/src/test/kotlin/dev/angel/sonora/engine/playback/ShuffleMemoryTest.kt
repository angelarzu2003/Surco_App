package dev.angel.sonora.engine.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class ShuffleMemoryTest {

    @Test
    fun `the original order survives being saved`() {
        val order = mapOf("c" to 2, "a" to 0, "b" to 1)
        assertEquals(order, ShuffleMemory.decode(ShuffleMemory.encode(order)))
    }

    @Test
    fun `an order saved by an older version is still understood`() {
        assertEquals(mapOf("a" to 0, "r-b" to 1), ShuffleMemory.decode("track:1#a\ntrack:2#r-b"))
    }

    @Test
    fun `nothing saved is an empty order`() {
        assertEquals(emptyMap<String, Int>(), ShuffleMemory.decode(null))
        assertEquals(emptyMap<String, Int>(), ShuffleMemory.decode(ShuffleMemory.encode(emptyMap())))
    }
}
