package dev.angel.sonora.health

import org.junit.Assert.assertEquals
import org.junit.Test

class MemoryNotesTest {

    private val notes = MemoryNotes()

    @Test
    fun `the same warning over and over is noted once a minute`() {
        // Tres minutos a veinte por segundo, como los manda Android con poca memoria.
        val noted = (0L until 180_000L step 50L).filter { notes.isNew(level = 40, nowMs = it) }
        assertEquals(listOf(0L, 60_000L, 120_000L), noted)
    }

    @Test
    fun `a different level is noted right away, even if they alternate`() {
        val noted = (0L until 1_000L step 50L).flatMap { now -> listOf(10, 15).filter { notes.isNew(it, now) } }
        assertEquals(listOf(10, 15), noted)
    }
}
