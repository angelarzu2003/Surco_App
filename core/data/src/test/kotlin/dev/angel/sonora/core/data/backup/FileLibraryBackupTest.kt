package dev.angel.sonora.core.data.backup

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.data.DatabaseTest
import dev.angel.sonora.core.data.online.RoomRemoteTrackRepository
import dev.angel.sonora.core.domain.model.ExploreGenre
import dev.angel.sonora.core.domain.model.Feedback
import dev.angel.sonora.core.domain.model.OnlineSearchResults
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.repository.BackupSummary
import dev.angel.sonora.core.domain.streaming.OnlineCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FileLibraryBackupTest : DatabaseTest() {

    /** Guarda las pistas en línea en la misma base (como el catálogo real). */
    private fun catalog(): OnlineCatalog {
        val remote = RoomRemoteTrackRepository(db, db.trackDao(), Dispatchers.IO)
        return object : OnlineCatalog {
            override val availableSources: Flow<Set<TrackSource>> = flowOf(emptySet())
            override suspend fun search(query: String) = OnlineSearchResults(query, emptyMap())
            override suspend fun trending(source: TrackSource, genre: ExploreGenre?): List<RemoteTrack> = emptyList()
            override suspend fun save(tracks: List<RemoteTrack>): List<Track> = remote.upsert(tracks)
        }
    }

    private fun backup() = FileLibraryBackup(ApplicationProvider.getApplicationContext(), library, playlists, catalog(), Dispatchers.IO)

    @Test
    fun `likes and playlists go to another copy of the app and back`() = runTest {
        // "Teléfono" de origen: dos canciones locales y una de YouTube, con Me gusta y una lista.
        val (luz, marea) = seed(entity("1", title = "Luz de neón", artist = "Faros"), entity("2", title = "Marea alta", artist = "Faros"))
        val glimpse = catalog().save(listOf(RemoteTrack(TrackSource.YOUTUBE, "20zVdUxZdwg", "Glimpse of Us", "Joji", durationMs = 234_000))).single()
        library.setFeedback(luz.id, Feedback.LIKE)
        library.setFeedback(glimpse.id, Feedback.LIKE)
        val list = playlists.create("pato")
        playlists.addTracks(list, listOf(marea.id, glimpse.id), allowDuplicates = true)
        val file = backup().snapshot()
        assertEquals(2, file.likes.size)

        // Otra copia de la app (base vacía) con los mismos archivos: el id de MediaStore cambió en uno.
        closeDatabase()
        createDatabase()
        seed(entity("1", title = "Luz de neón", artist = "Faros"), entity("99", title = "Marea alta", artist = "Faros"))
        val summary = backup().restore(file)

        assertEquals(BackupSummary(likes = 2, playlists = 1, missing = 0), summary)
        assertEquals(setOf("Luz de neón", "Glimpse of Us"), library.observeTracks(TrackFilter.Liked).first().mapTo(HashSet()) { it.title })
        val restored = playlists.observePlaylists().first().single()
        assertEquals("pato", restored.name)
        assertEquals(listOf("Marea alta", "Glimpse of Us"), playlists.getEntries(restored.id).map { it.track.title })

        // Importar dos veces no duplica la lista ni los Me gusta.
        assertEquals(BackupSummary(likes = 0, playlists = 0, missing = 0), backup().restore(file))
    }

    @Test
    fun `songs that are not on this phone are counted as missing`() = runTest {
        val file = BackupFile(likes = listOf(BackupTrack(source = "local", id = "5", title = "No está", artist = "Nadie", durationMs = 100_000)))
        assertEquals(BackupSummary(likes = 0, playlists = 0, missing = 1), backup().restore(file))
    }
}
