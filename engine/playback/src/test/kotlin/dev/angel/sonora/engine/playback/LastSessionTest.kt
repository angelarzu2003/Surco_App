package dev.angel.sonora.engine.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LastSessionTest {

    @Test
    fun `a small queue is saved whole`() {
        val ids = (1..10).map { "track:$it#x" }
        assertEquals(ids to 4, LastSession.window(ids, 4))
    }

    @Test
    fun `a huge queue keeps a window around the current song, mostly ahead`() {
        val ids = (0 until 2_000).map { "track:$it#x" }
        val (kept, index) = LastSession.window(ids, 1_000, max = 100)
        assertEquals(100, kept.size)
        assertEquals("track:1000#x", kept[index])
        assertEquals(20, index)
        val (atStart, first) = LastSession.window(ids, 3, max = 100)
        assertEquals("track:3#x", atStart[first])
    }

    @Test
    fun `songs that no longer exist are skipped and the current one keeps its place`() {
        val (items, index, keeps) = LastSession.remap(listOf("a", null, "c", "d"), 2)
        assertEquals(listOf("a", "c", "d"), items)
        assertEquals(1, index)
        assertTrue(keeps)
    }

    @Test
    fun `if the current song is gone, it continues with the next one from the start`() {
        val (items, index, keeps) = LastSession.remap(listOf("a", "b", null, "d"), 2)
        assertEquals("d", items[index])
        assertFalse(keeps)
        val (_, last, _) = LastSession.remap(listOf("a", "b", null), 2)
        assertEquals(1, last)
    }
}
