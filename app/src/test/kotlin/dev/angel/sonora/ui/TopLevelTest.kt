package dev.angel.sonora.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class TopLevelTest {

    @Test
    fun `videos always has its tab, next to the library`() {
        assertEquals(listOf(TopLevel.HOME, TopLevel.LIBRARY, TopLevel.VIDEOS, TopLevel.EXPLORE), TopLevel.entries)
    }
}
