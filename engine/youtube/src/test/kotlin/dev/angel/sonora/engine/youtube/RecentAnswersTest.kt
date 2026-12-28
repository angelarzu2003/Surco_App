package dev.angel.sonora.engine.youtube

import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecentAnswersTest {

    private var now = 0L
    private var asked = 0
    private val recent = RecentAnswers<String> { now }

    private suspend fun ask(query: String) = recent.getOrAsk(query) { listOf("$query ${++asked}") }

    @Test
    fun `the same search is asked once for a while`() = runTest {
        assertEquals(listOf("Joji 1"), ask("Joji"))
        assertEquals(listOf("Joji 1"), ask(" joji "))
        assertEquals(listOf("Kungs 2"), ask("Kungs"))
        now = 10 * 60_000L
        assertEquals(listOf("Joji 3"), ask("Joji"))
    }

    @Test
    fun `a failure or an empty answer is not remembered`() = runTest {
        assertTrue(runCatching { recent.getOrAsk("Joji") { throw IOException("sin red") } }.isFailure)
        assertEquals(emptyList<String>(), recent.getOrAsk("Joji") { emptyList() })
        assertEquals(listOf("Joji 1"), ask("Joji"))
    }
}
