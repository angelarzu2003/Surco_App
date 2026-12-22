package dev.angel.sonora.engine.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class ShuffleMemoryTest {

    @Test
    fun `the original order survives being saved`() {
        val order = mapOf("track:3#c" to 2, "track:1#a" to 0, "track:2#b" to 1)
        assertEquals(order, ShuffleMemory.decode(ShuffleMemory.encode(order)))
    }

    @Test
    fun `nothing saved is an empty order`() {
        assertEquals(emptyMap<String, Int>(), ShuffleMemory.decode(null))
        assertEquals(emptyMap<String, Int>(), ShuffleMemory.decode(ShuffleMemory.encode(emptyMap())))
    }
}
