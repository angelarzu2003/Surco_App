package dev.angel.sonora.feature.home

import org.junit.Assert.assertEquals
import org.junit.Test

class QuickAccessCellsTest {
    @Test
    fun `only full rows of three are shown, up to nine`() {
        assertEquals(9, visibleCells((1..14).toList()).size)
        assertEquals(6, visibleCells((1..7).toList()).size)
        assertEquals(3, visibleCells((1..5).toList()).size)
    }

    @Test
    fun `fewer than a row are all shown`() {
        assertEquals(listOf(1, 2), visibleCells(listOf(1, 2)))
        assertEquals(emptyList<Int>(), visibleCells(emptyList<Int>()))
    }
}
