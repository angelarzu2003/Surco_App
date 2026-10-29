package dev.angel.sonora.core.domain.ordering

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FractionalPositionTest {

    private val positions = FractionalPosition.evenlySpaced(5) // 1024, 2048, 3072, 4096, 5120

    /** Aplica el movimiento y devuelve el orden resultante de los índices originales. */
    private fun orderAfterMove(from: Int, to: Int): List<Int> {
        val newPos = FractionalPosition.forMove(positions, from, to)!!
        val updated = positions.toMutableList().apply { this[from] = newPos }
        return updated.indices.sortedBy { updated[it] }
    }

    @Test
    fun `append starts at STEP and grows`() {
        assertEquals(FractionalPosition.STEP, FractionalPosition.append(null), 0.0)
        assertEquals(3 * FractionalPosition.STEP, FractionalPosition.append(2 * FractionalPosition.STEP), 0.0)
    }

    @Test
    fun `between returns the midpoint`() {
        assertEquals(1536.0, FractionalPosition.between(1024.0, 2048.0), 0.0)
        assertTrue(FractionalPosition.between(null, 1024.0) < 1024.0)
        assertTrue(FractionalPosition.between(5120.0, null) > 5120.0)
    }

    @Test
    fun `move down keeps every other element in place`() {
        assertEquals(listOf(1, 2, 3, 0, 4), orderAfterMove(from = 0, to = 3))
    }

    @Test
    fun `move up keeps every other element in place`() {
        assertEquals(listOf(0, 4, 1, 2, 3), orderAfterMove(from = 4, to = 1))
    }

    @Test
    fun `move to the ends`() {
        assertEquals(listOf(2, 0, 1, 3, 4), orderAfterMove(from = 2, to = 0))
        assertEquals(listOf(0, 1, 3, 4, 2), orderAfterMove(from = 2, to = 4))
    }

    @Test
    fun `same index returns the current position`() {
        assertEquals(positions[2], FractionalPosition.forMove(positions, 2, 2)!!, 0.0)
    }

    @Test
    fun `repeated inserts in the same gap eventually ask for a rebalance`() {
        var before = 1024.0
        val after = 2048.0
        var moves = 0
        while (!FractionalPosition.needsRebalance(before, after) && moves < 1_000) {
            before = FractionalPosition.between(before, after)
            moves++
        }
        assertTrue("Debe pedir renumerar antes de perder precisión", moves in 20..999)
        assertNull(FractionalPosition.forMove(listOf(before, after, 4096.0), from = 2, to = 1))
    }
}
