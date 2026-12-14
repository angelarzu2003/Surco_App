package dev.angel.sonora.update

import org.junit.Assert.assertEquals
import org.junit.Test

class IaDownloadSegmentsTest {
    @Test
    fun `the pieces cover the whole file without gaps or overlaps`() {
        listOf(16L * 1024 * 1024, 948_592_640L, 528_089_517L).forEach { bytes ->
            val pieces = IaDownloadWorker.segments(bytes, 6)
            assertEquals(6, pieces.size)
            assertEquals(0L, pieces.first().first)
            assertEquals(bytes - 1, pieces.last().last)
            pieces.zipWithNext().forEach { (a, b) -> assertEquals(a.last + 1, b.first) }
            assertEquals(bytes, pieces.sumOf { it.last - it.first + 1 })
        }
    }
}
