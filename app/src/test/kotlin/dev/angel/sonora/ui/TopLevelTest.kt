package dev.angel.sonora.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class TopLevelTest {

    @Test
    fun `videos has its own tab unless it is turned off in settings`() {
        assertEquals(listOf(TopLevel.HOME, TopLevel.LIBRARY, TopLevel.VIDEOS, TopLevel.EXPLORE), TopLevel.shown(videos = true))
        assertEquals(listOf(TopLevel.HOME, TopLevel.LIBRARY, TopLevel.EXPLORE), TopLevel.shown(videos = false))
    }
}
