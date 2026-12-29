package dev.angel.sonora.engine.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchPaceTest {

    private var now = 1_000L
    private val pace = SearchPace { now }

    /** Busca [count] seguidas, esperando su turno como al importar; devuelve cuántos segundos tomó. */
    private fun search(count: Int, eachTakesMs: Long = 400): Double {
        val start = now
        repeat(count) {
            now += pace.waitMs()
            pace.onSearch()
            now += eachTakesMs
        }
        return (now - start) / 1000.0
    }

    @Test
    fun `a short list does not wait at all`() {
        assertEquals("5 canciones a 0.4 s cada una", 2.0, search(5), 0.01)
    }

    @Test
    fun `a long list keeps to one search every two seconds`() {
        val start = now
        var done = 0
        while (now - start < 51_000) {
            search(1)
            done++
        }
        assertTrue("en los 51 s en que YouTube no aguantó 108 van $done", done < 35)
        assertEquals("y las demás, una cada 2 s", 400.0, search(200), 2.0)
    }

    @Test
    fun `after a while without searching the first ones go straight out again`() {
        search(100)
        assertTrue(pace.waitMs() > 0)
        now += 60_000
        assertEquals(0, pace.waitMs())
        assertEquals(2.0, search(5), 0.01)
    }

    @Test
    fun `what is searched by hand counts for the list, and never waits itself`() {
        repeat(15) { pace.onSearch() }
        assertEquals("diez de más, a 2 s cada una", 20_000, pace.waitMs())
    }
}
