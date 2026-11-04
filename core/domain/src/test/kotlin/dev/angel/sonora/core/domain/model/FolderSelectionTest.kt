package dev.angel.sonora.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderSelectionTest {

    private val all = listOf("Music/", "Music/Rock/", "Music/Jazz/", "WhatsApp/Media/Audio/", "WhatsApp/Media/Voice Notes/")

    @Test
    fun `excluding a parent hides every subfolder`() {
        val excluded = FolderSelection.update(all, emptySet(), listOf("WhatsApp/"), include = false)
        assertEquals(setOf("WhatsApp/"), excluded)
        assertFalse(FolderSelection.isIncluded("WhatsApp/Media/Voice Notes/", excluded))
        assertTrue(FolderSelection.isIncluded("Music/Rock/", excluded))
    }

    @Test
    fun `excluding many folders keeps only the topmost ones`() {
        val excluded = FolderSelection.update(all, setOf("Music/Rock/"), listOf("Music/", "Music/Jazz/"), include = false)
        assertEquals(setOf("Music/"), excluded)
    }

    @Test
    fun `including a child of an excluded parent keeps its siblings out`() {
        val excluded = FolderSelection.update(all, setOf("Music/"), listOf("Music/Rock/"), include = true)
        assertTrue(FolderSelection.isIncluded("Music/Rock/", excluded))
        assertFalse(FolderSelection.isIncluded("Music/Jazz/", excluded))
    }

    @Test
    fun `groups by the first segment and spots non music folders`() {
        assertEquals("WhatsApp/", FolderSelection.groupOf("WhatsApp/Media/Audio/"))
        assertTrue(FolderSelection.looksLikeNonMusic("WhatsApp/Media/Voice Notes/"))
        assertTrue(FolderSelection.looksLikeNonMusic("Recordings/"))
        assertFalse(FolderSelection.looksLikeNonMusic("Music/Rock/"))
    }
}
