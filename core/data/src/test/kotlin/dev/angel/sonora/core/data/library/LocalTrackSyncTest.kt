package dev.angel.sonora.core.data.library

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.data.DatabaseTest
import dev.angel.sonora.core.domain.model.TrackFilter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LocalTrackSyncTest : DatabaseTest() {

    @Test
    fun `first scan adds everything`() = runTest {
        val result = sync.replace(listOf(entity("1"), entity("2"), entity("3")))
        assertEquals(3, result.trackCount)
        assertEquals(3, result.added)
        assertEquals(0, result.removed)
    }

    @Test
    fun `rescan keeps ids of existing songs, adds new ones and removes missing ones`() = runTest {
        val before = seed(entity("1"), entity("2"), entity("3"))
        val result = sync.replace(listOf(entity("1", title = "Renombrada"), entity("3"), entity("4")))

        assertEquals(1, result.added)
        assertEquals(1, result.removed)
        val after = library.observeTracks(TrackFilter.All).first()
        assertEquals(setOf("1", "3", "4"), after.map { it.uri.substringAfterLast('/') }.toSet())
        // Mismo id → las listas y el historial siguen apuntando a la canción.
        assertEquals(before[0].id, after.first { it.uri.endsWith("/1") }.id)
        assertEquals("Renombrada", after.first { it.uri.endsWith("/1") }.title)
    }

    @Test
    fun `a song deleted from the phone also leaves its playlists`() = runTest {
        val (a, b) = seed(entity("1"), entity("2"))
        val playlist = playlists.create("Favoritas")
        playlists.addTracks(playlist, listOf(a.id, b.id), allowDuplicates = false)

        sync.replace(listOf(entity("1")))

        assertEquals(listOf(a.id), playlists.getEntries(playlist).map { it.track.id })
    }

    @Test
    fun `a file with an endless title does not stop the library from opening`() = runTest {
        sync.replace(listOf(entity("1", title = "a".repeat(3_000_000)), entity("2")))

        val songs = library.observeTracks(TrackFilter.All).first()
        assertEquals(2, songs.size)
        assertEquals(1_000, songs.maxOf { it.title.length })
    }

    private fun fromFolder(sourceId: String) = entity(sourceId).copy(uri = "content://docs/tree/primary%3AMusic/document/$sourceId")

    @Test
    fun `the same file reached through a chosen folder keeps its playlists and id`() = runTest {
        val (a) = seed(entity("1"))
        val playlist = playlists.create("Favoritas")
        playlists.addTracks(playlist, listOf(a.id), allowDuplicates = false)

        val result = sync.replace(listOf(fromFolder("primary%3AMusic%2Fa.mp3")))

        assertEquals(0, result.added)
        assertEquals(0, result.removed)
        val after = library.observeTracks(TrackFilter.All).first().single()
        assertEquals(a.id, after.id)
        assertTrue(after.uri.startsWith("content://docs/"))
        assertEquals(listOf(a.id), playlists.getEntries(playlist).map { it.track.id })
    }

    @Test
    fun `what cannot be reached right now is kept instead of deleted`() = runTest {
        val (a) = seed(entity("1"))
        val playlist = playlists.create("Favoritas")
        playlists.addTracks(playlist, listOf(a.id), allowDuplicates = false)

        val result = sync.replace(emptyList()) { uri -> uri.startsWith("content://media/") }

        assertEquals(0, result.removed)
        assertEquals(listOf(a.id), playlists.getEntries(playlist).map { it.track.id })
    }

    @Test
    fun `a file seen both ways counts once`() {
        val merged = LocalTrackSync.merge(listOf(entity("1")), listOf(fromFolder("a"), fromFolder("b").copy(sizeBytes = 5)))
        assertEquals(listOf("1", "b"), merged.map { it.sourceId })
    }

    @Test
    fun `excluded folders also exclude subfolders`() {
        val excluded = setOf("Music/Podcasts/")
        assertTrue(LocalTrackSync.isExcluded("Music/Podcasts/", excluded))
        assertTrue(LocalTrackSync.isExcluded("Music/Podcasts/2024/", excluded))
        assertFalse(LocalTrackSync.isExcluded("Music/Rock/", excluded))
        assertFalse(LocalTrackSync.isExcluded(null, excluded))
    }

    @Test
    fun `opus files reported as ogg are recognized by their extension`() {
        // Encontrado en el emulador: "Eres.opus" aparecía como Vorbis.
        assertEquals("audio/opus", LocalTrackSync.refineMimeType("audio/ogg", "02 Eres.opus"))
        assertEquals("audio/ogg", LocalTrackSync.refineMimeType("audio/ogg", "tema.ogg"))
        assertEquals("audio/flac", LocalTrackSync.refineMimeType("audio/flac", "a.flac"))
    }

    @Test
    fun `folders are summarized with their song count`() {
        val folders = LocalTrackSync.foldersOf(
            listOf(entity("1", folder = "Music/B/"), entity("2", folder = "Music/A/"), entity("3", folder = "Music/B/")),
        )
        assertEquals(listOf("Music/A/" to 1, "Music/B/" to 2), folders.map { it.path to it.trackCount })
        assertEquals("B", folders[1].name)
    }
}
