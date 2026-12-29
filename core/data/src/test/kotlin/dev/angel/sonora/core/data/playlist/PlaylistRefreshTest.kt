package dev.angel.sonora.core.data.playlist

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.data.DatabaseTest
import dev.angel.sonora.core.data.online.RoomRemoteTrackRepository
import dev.angel.sonora.core.domain.model.ExploreGenre
import dev.angel.sonora.core.domain.model.OnlineSearchResults
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.repository.LinkImportState
import dev.angel.sonora.core.domain.repository.LinkedPlaylist
import dev.angel.sonora.core.domain.repository.PlaylistLinkReader
import dev.angel.sonora.core.domain.streaming.OnlineCatalog
import dev.angel.sonora.core.testing.FakeNetworkStatus
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

/** "Actualizar desde el enlace" con la base real: solo se agregan las canciones nuevas, al final. */
@RunWith(AndroidJUnit4::class)
class PlaylistRefreshTest : DatabaseTest() {

    private var remoteSongs = listOf("v1" to "Glimpse of Us", "v2" to "Run")

    /** Las que la lista ya tenía cada vez que se leyó el enlace. */
    private val had = mutableListOf<List<String>>()

    /** YouTube deja de contestar antes de acabar la lista. */
    private var mute = false
    private val later = mutableListOf<PlaylistId>()

    private val reader = object : PlaylistLinkReader {
        override fun supports(link: String) = link.startsWith("https://lista/")
        override suspend fun read(link: String, have: List<Track>, onProgress: suspend (done: Int, total: Int) -> Unit): LinkedPlaylist {
            had += have.map { it.title }
            return LinkedPlaylist(
                name = "pato",
                found = remoteSongs.map { (id, title) -> RemoteTrack(TrackSource.YOUTUBE, id, title, "Joji", durationMs = 200_000) },
                total = remoteSongs.size,
                unanswered = mute,
            )
        }
    }

    private fun catalog(): OnlineCatalog {
        val remote = RoomRemoteTrackRepository(db, db.trackDao(), Dispatchers.IO)
        return object : OnlineCatalog {
            override val availableSources: Flow<Set<TrackSource>> = flowOf(emptySet())
            override suspend fun search(query: String) = OnlineSearchResults(query, emptyMap())
            override suspend fun trending(source: TrackSource, genre: ExploreGenre?): List<RemoteTrack> = emptyList()
            override suspend fun save(tracks: List<RemoteTrack>): List<Track> = remote.upsert(tracks)
        }
    }

    @Test
    fun `an imported playlist remembers its link and later adds only the new songs`() = runTest {
        val importer = DefaultPlaylistLinkImporter(setOf(reader), catalog(), playlists, FakeNetworkStatus(true), later::add, this)
        importer.start("https://lista/pato")
        // La base corre en hilos de verdad: se espera a que termine.
        val id = (importer.state.first { it is LinkImportState.Done } as LinkImportState.Done).playlistId
        assertEquals("https://lista/pato", playlists.observePlaylist(id).first()?.sourceUrl)
        assertEquals(0, importer.refresh(id))

        // En YouTube Music le agregaron una canción.
        remoteSongs = remoteSongs + ("v3" to "Sanctuary")
        assertEquals(1, importer.refreshAll())
        assertEquals(listOf("Glimpse of Us", "Run", "Sanctuary"), playlists.getEntries(id).map { it.track.title })
        // Al importarla no había ninguna; después se dice cuáles están, para no buscarlas otra vez.
        assertEquals(listOf(emptyList(), listOf("Glimpse of Us", "Run"), listOf("Glimpse of Us", "Run")), had)
    }

    @Test
    fun `a list left halfway gets the missing songs later, in their order`() = runTest {
        val importer = DefaultPlaylistLinkImporter(setOf(reader), catalog(), playlists, FakeNetworkStatus(true), later::add, this)
        val all = listOf("v1" to "Glimpse of Us", "v2" to "Run", "v3" to "Sanctuary", "v4" to "Die For You")
        mute = true
        remoteSongs = all.take(1)
        importer.start("https://lista/pato")
        val id = (importer.state.first { it is LinkImportState.Done } as LinkImportState.Done).playlistId
        assertEquals(listOf(id), later)

        // A los 25 minutos contestó dos más y se volvió a callar: falta otra vuelta.
        remoteSongs = all.take(3)
        assertEquals(false, importer.finish(id))
        mute = false
        remoteSongs = all
        assertEquals(true, importer.finish(id))

        assertEquals(all.map { it.second }, playlists.getEntries(id).map { it.track.title })
        assertEquals("quien la termina se vuelve a programar solo", listOf(id), later)
    }

    @Test
    fun `updating by hand while YouTube does not answer says so, and tries again later`() = runTest {
        val importer = DefaultPlaylistLinkImporter(setOf(reader), catalog(), playlists, FakeNetworkStatus(true), later::add, this)
        importer.start("https://lista/pato")
        val id = (importer.state.first { it is LinkImportState.Done } as LinkImportState.Done).playlistId
        mute = true

        assertThrows(IOException::class.java) { runBlocking { importer.refresh(id) } }
        assertEquals(listOf(id), later)
    }

    @Test
    fun `a song taken out by hand does not come back, unless it is added again`() = runTest {
        val importer = DefaultPlaylistLinkImporter(setOf(reader), catalog(), playlists, FakeNetworkStatus(true), later::add, this)
        importer.start("https://lista/pato")
        val id = (importer.state.first { it is LinkImportState.Done } as LinkImportState.Done).playlistId
        fun titles() = runBlocking { playlists.getEntries(id).map { it.track.title } }

        val removed = playlists.removeEntry(id, playlists.getEntries(id).first().entryId)!!
        assertEquals("no vuelve", 0, importer.refresh(id))
        assertEquals(listOf("Run"), titles())

        // Borrar la lista y deshacer tampoco lo olvida.
        playlists.restore(playlists.delete(id)!!)
        assertEquals(0, importer.refresh(id))

        // Agregada otra vez a mano y borrada del todo en la otra app: es una más de la lista.
        playlists.addTracks(id, listOf(removed.track.id), allowDuplicates = true)
        assertEquals(emptySet<String>(), playlists.removedSongs(id))
        assertEquals(listOf("Run", "Glimpse of Us"), titles())
    }

    @Test
    fun `undoing the removal of a song forgets it was removed`() = runTest {
        val importer = DefaultPlaylistLinkImporter(setOf(reader), catalog(), playlists, FakeNetworkStatus(true), later::add, this)
        importer.start("https://lista/pato")
        val id = (importer.state.first { it is LinkImportState.Done } as LinkImportState.Done).playlistId
        val removed = playlists.removeEntry(id, playlists.getEntries(id).first().entryId)!!
        assertEquals(1, playlists.removedSongs(id).size)
        playlists.restoreEntry(id, removed)
        assertEquals(emptySet<String>(), playlists.removedSongs(id))
    }
}
