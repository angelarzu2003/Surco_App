package dev.angel.sonora.engine.streaming.catalog

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchRaceTest {
    private fun answer(afterMs: Long, items: List<String>?): suspend () -> List<String>? = {
        delay(afterMs)
        items
    }

    @Test
    fun `a quick empty answer does not beat a slow one with results`() = runTest {
        assertEquals(listOf("a"), firstFound(listOf(answer(3_000, listOf("a")), answer(0, emptyList())), 1_200))
        assertEquals(listOf("a"), firstFound(listOf(answer(0, emptyList()), answer(3_000, listOf("a"))), 1_200))
    }

    @Test
    fun `the first with results wins and the rest are cancelled`() = runTest {
        assertEquals(listOf("b"), firstFound(listOf(answer(60_000, listOf("a")), answer(100, listOf("b"))), 1_200))
        assertEquals(1_300L, testScheduler.currentTime)
    }

    @Test
    fun `empty means nothing found and null means nobody answered`() = runTest {
        assertEquals(emptyList<String>(), firstFound(listOf(answer(0, null), answer(0, emptyList())), 1_200))
        assertEquals(emptyList<String>(), firstFound(listOf(answer(0, emptyList()), answer(0, null)), 1_200))
        assertNull(firstFound(listOf(answer(0, null), answer(0, null)), 1_200))
        assertNull(firstFound(emptyList<suspend () -> List<String>?>(), 1_200))
    }
}
