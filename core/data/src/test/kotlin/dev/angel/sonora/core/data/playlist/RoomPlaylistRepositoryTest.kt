package dev.angel.sonora.core.data.playlist

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.data.DatabaseTest
import dev.angel.sonora.core.domain.model.AddToPlaylistResult
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.Track
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomPlaylistRepositoryTest : DatabaseTest() {

    private suspend fun titles(id: PlaylistId) = playlists.getEntries(id).map { it.track.title }

    private suspend fun playlistWith(tracks: List<Track>): PlaylistId {
        val id = playlists.create("  Para correr  ", " rápidas ")
        playlists.addTracks(id, tracks.map { it.id }, allowDuplicates = false)
        return id
    }

    @Test
    fun `create trims the name and songs keep the order they were added in`() = runTest {
        val tracks = seed(entity("1", title = "A"), entity("2", title = "B"), entity("3", title = "C"))
        val id = playlistWith(tracks)

        val playlist = playlists.observePlaylist(id).first()!!
        assertEquals("Para correr", playlist.name)
        assertEquals("rápidas", playlist.description)
        assertEquals(3, playlist.trackCount)
        assertEquals(listOf("A", "B", "C"), titles(id))
    }

    @Test
    fun `duplicates are reported and nothing is added until confirmed`() = runTest {
        val (a, b) = seed(entity("1", title = "A"), entity("2", title = "B"))
        val id = playlistWith(listOf(a))

        val result = playlists.addTracks(id, listOf(a.id, b.id), allowDuplicates = false)
        assertEquals(AddToPlaylistResult.Duplicates(setOf(a.id)), result)
        assertEquals(listOf("A"), titles(id))

        assertEquals(AddToPlaylistResult.Added(2), playlists.addTracks(id, listOf(a.id, b.id), allowDuplicates = true))
        assertEquals(listOf("A", "A", "B"), titles(id))
    }

    @Test
    fun `moving an entry changes the order and survives reloading`() = runTest {
        val tracks = seed(entity("1", title = "A"), entity("2", title = "B"), entity("3", title = "C"), entity("4", title = "D"))
        val id = playlistWith(tracks)
        val entries = playlists.getEntries(id)

        playlists.moveEntry(id, entries[3].entryId, toIndex = 0)
        assertEquals(listOf("D", "A", "B", "C"), titles(id))

        playlists.moveEntry(id, entries[0].entryId, toIndex = 3)
        assertEquals(listOf("D", "B", "C", "A"), titles(id))
    }

    @Test
    fun `many moves into the same gap trigger a renumbering and keep the right order`() = runTest {
        val tracks = seed(entity("1", title = "A"), entity("2", title = "B"), entity("3", title = "C"))
        val id = playlistWith(tracks)

        // Alterna B y C en la posición 1 hasta agotar la precisión entre A y la siguiente.
        repeat(MANY_MOVES) {
            val current = playlists.getEntries(id)
            playlists.moveEntry(id, current[2].entryId, toIndex = 1)
        }
        val final = titles(id)
        assertEquals("A", final.first())
        assertEquals(setOf("B", "C"), final.drop(1).toSet())
        val positions = playlists.getEntries(id).map { it.position }
        assertEquals(positions.sorted(), positions)
        assertEquals(positions.size, positions.toSet().size)
    }

    @Test
    fun `removing an entry can be undone in the same place`() = runTest {
        val tracks = seed(entity("1", title = "A"), entity("2", title = "B"), entity("3", title = "C"))
        val id = playlistWith(tracks)
        val middle = playlists.getEntries(id)[1]

        val removed = playlists.removeEntry(id, middle.entryId)!!
        assertEquals(listOf("A", "C"), titles(id))

        playlists.restoreEntry(id, removed)
        assertEquals(listOf("A", "B", "C"), titles(id))
    }

    @Test
    fun `deleting a playlist can be undone with all its songs`() = runTest {
        val tracks = seed(entity("1", title = "A"), entity("2", title = "B"))
        val id = playlistWith(tracks)

        val snapshot = playlists.delete(id)!!
        assertNull(playlists.observePlaylist(id).first())

        playlists.restore(snapshot)
        assertEquals("Para correr", playlists.observePlaylist(id).first()?.name)
        assertEquals(listOf("A", "B"), titles(id))
    }

    @Test
    fun `undoing a delete skips songs that disappeared meanwhile`() = runTest {
        val tracks = seed(entity("1", title = "A"), entity("2", title = "B"))
        val id = playlistWith(tracks)
        val snapshot = playlists.delete(id)!!

        sync.replace(listOf(entity("2", title = "B")))
        playlists.restore(snapshot)

        assertEquals(listOf("B"), titles(id))
    }

    @Test
    fun `a custom cover replaces the collage`() = runTest {
        val id = playlists.create("Con portada")
        playlists.setCover(id, "file:///covers/1_1.jpg")
        assertEquals(listOf("file:///covers/1_1.jpg"), playlists.observePlaylist(id).first()?.artwork)

        playlists.setCover(id, null)
        assertTrue(playlists.observePlaylist(id).first()!!.artwork.isEmpty())
    }

    private companion object {
        const val MANY_MOVES = 80
    }
}
