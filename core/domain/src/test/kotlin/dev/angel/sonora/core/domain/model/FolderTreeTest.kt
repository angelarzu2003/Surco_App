package dev.angel.sonora.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderTreeTest {

    private fun folder(path: String, count: Int, artwork: String? = null) = FolderSummary(path, count, artwork)

    @Test
    fun `flat paths become a tree with totals`() {
        val tree = FolderTree.build(listOf(folder("Music/Rock/", 3, "a"), folder("Music/Pop/", 2), folder("Download/", 1)))

        assertEquals(listOf("Download", "Music"), tree.map { it.name })
        val music = tree.single { it.name == "Music" }
        assertEquals(5, music.totalCount)
        assertEquals(0, music.directCount)
        assertEquals(listOf("Pop", "Rock"), music.children.map { it.name })
        assertEquals("a", music.artworkUri)
    }

    @Test
    fun `a folder with songs and subfolders keeps both`() {
        val tree = FolderTree.build(listOf(folder("Music/", 4), folder("Music/Rock/", 3), folder("Download/", 1)))
        val music = tree.single { it.name == "Music" }
        assertEquals(4, music.directCount)
        assertEquals(7, music.totalCount)
        assertEquals(1, music.children.size)
    }

    @Test
    fun `empty levels with a single child are merged`() {
        val tree = FolderTree.build(listOf(folder("Music/Discos/2020/", 5), folder("Download/", 1)))
        val merged = tree.single { it.name != "Download" }
        assertEquals("Music/Discos/2020", merged.name)
        assertEquals("Music/Discos/2020/", merged.path)
        assertTrue(merged.isLeaf)
    }

    @Test
    fun `when everything hangs from one folder it starts inside it`() {
        val tree = FolderTree.build(listOf(folder("Music/Rock/", 3), folder("Music/Pop/", 2)))
        assertEquals(listOf("Pop", "Rock"), tree.map { it.name })
    }

    @Test
    fun `find and trail locate nested folders`() {
        val tree = FolderTree.build(
            listOf(folder("Music/Rock/80s/", 1), folder("Music/Rock/90s/", 1), folder("Music/Pop/", 1), folder("Download/", 1)),
        )
        assertEquals("80s", FolderTree.find(tree, "Music/Rock/80s/")?.name)
        assertNull(FolderTree.find(tree, "Music/Jazz/"))
        assertEquals(listOf("Music", "Rock", "80s"), FolderTree.trail(tree, "Music/Rock/80s/").map { it.name })
        assertTrue(FolderTree.trail(tree, "Nada/").isEmpty())
    }

    @Test
    fun `no folders no tree`() {
        assertTrue(FolderTree.build(emptyList()).isEmpty())
    }
}
