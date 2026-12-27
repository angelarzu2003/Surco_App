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
import dev.angel.sonora.core.domain.repository.BackupPreview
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
        val glimpse = catalog().save(
            listOf(RemoteTrack(TrackSource.YOUTUBE, "20zVdUxZdwg", "Glimpse of Us", "Joji", durationMs = 234_000)),
        ).single()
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

        // A una lista que ya existe se le agrega lo que le falta, y se dice.
        playlists.removeEntry(restored.id, playlists.getEntries(restored.id).first().entryId)
        assertEquals(BackupSummary(likes = 0, playlists = 0, missing = 0, completed = 1), backup().restore(file))
        assertEquals(
            setOf("Marea alta", "Glimpse of Us"),
            playlists.getEntries(restored.id).mapTo(HashSet()) { it.track.title },
        )
    }

    @Test
    fun `likes and playlists come back in the order they had`() = runTest {
        val songs = (1..40).map { entity("$it", title = "Canción $it", artist = "Faros") }
        val tracks = seed(*songs.toTypedArray())
        tracks.forEach { library.setFeedback(it.id, Feedback.LIKE) }
        // Una que la persona subió a mano, y las listas de la más vieja a la más nueva.
        library.moveLiked(tracks[4].id, 0)
        listOf("Primera", "Segunda", "Tercera").forEach { name ->
            playlists.addTracks(playlists.create(name), listOf(tracks[0].id), allowDuplicates = true)
            Thread.sleep(2)
        }
        suspend fun likes() = library.observeTracks(TrackFilter.Liked).first().map { it.title }
        suspend fun lists() = playlists.observePlaylists().first().map { it.name }
        val likedBefore = likes()
        val listsBefore = lists()
        assertEquals("Canción 5", likedBefore.first())
        val file = backup().snapshot()

        closeDatabase()
        createDatabase()
        seed(*songs.toTypedArray())
        backup().restore(file)

        assertEquals(likedBefore, likes())
        assertEquals(listsBefore, lists())
    }

    @Test
    fun `the songs taken out of a linked playlist do not come back after a reinstall`() = runTest {
        val remotes = listOf("v1" to "Glimpse of Us", "v2" to "Run").map { (id, title) ->
            RemoteTrack(TrackSource.YOUTUBE, id, title, "Joji", durationMs = 200_000)
        }
        val list = playlists.create("pato")
        playlists.setSource(list, "https://www.youtube.com/playlist?list=PL1")
        playlists.addTracks(list, catalog().save(remotes).map { it.id }, allowDuplicates = true)
        playlists.removeEntry(list, playlists.getEntries(list).first().entryId)
        val file = backup().snapshot()

        closeDatabase()
        createDatabase()
        backup().restore(file)

        val restored = playlists.observePlaylists().first().single()
        assertEquals(listOf("Run"), playlists.getEntries(restored.id).map { it.track.title })
        assertEquals(setOf(remotes.first().uri), playlists.removedSongs(restored.id))

        // Si en este teléfono se volvió a agregar, ya no cuenta como quitada.
        playlists.addTracks(restored.id, catalog().save(remotes.take(1)).map { it.id }, allowDuplicates = true)
        backup().restore(file)
        assertEquals(emptySet<String>(), playlists.removedSongs(restored.id))
    }

    @Test
    fun `undoing the deletion of an imported playlist keeps its link`() = runTest {
        val id = playlists.create("De internet", "")
        playlists.setSource(id, "https://www.youtube.com/playlist?list=PL1")
        val snapshot = checkNotNull(playlists.delete(id))
        playlists.restore(snapshot)
        assertEquals("https://www.youtube.com/playlist?list=PL1", playlists.observePlaylists().first().single().sourceUrl)
    }

    @Test
    fun `a file exported by version 1_7_1 is still understood`() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val file = java.io.File(context.cacheDir, "sonora-respaldo.json").apply {
            writeText(
                """
                {"likes": [{"source": "youtube", "id": "20zVdUxZdwg", "title": "Glimpse of Us", "artist": "Joji", "durationMs": 234000}],
                 "playlists": [{"name": "pato", "tracks": [
                    {"source": "local", "id": "7", "title": "Marea alta", "artist": "Faros", "durationMs": 180000},
                    {"source": "local", "id": "7", "title": "Marea alta", "artist": "Faros", "durationMs": 180000}]}]}
                """.trimIndent(),
            )
        }
        val preview = backup().inspect(android.net.Uri.fromFile(file).toString())
        assertEquals(BackupPreview(likes = 1, playlists = 1, phoneSongs = 1), preview)

        // Con la canción ya en la biblioteca (leída de la carpeta, con otro id) se enlaza por nombre y duración.
        seed(entity("carpeta/marea", title = "Marea alta", artist = "Faros").copy(durationMs = 180_500))
        val summary = backup().import(android.net.Uri.fromFile(file).toString())
        assertEquals(BackupSummary(likes = 1, playlists = 1, missing = 0), summary)
        val restored = playlists.observePlaylists().first().single()
        assertEquals(listOf("Marea alta", "Marea alta"), playlists.getEntries(restored.id).map { it.track.title })
    }

    @Test(expected = java.io.IOException::class)
    fun `any other json is not taken for a backup`() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val file = java.io.File(context.cacheDir, "otro.json").apply { writeText("""{"name": "otra cosa"}""") }
        backup().inspect(android.net.Uri.fromFile(file).toString())
    }

    @Test
    fun `songs that are not on this phone are counted as missing`() = runTest {
        val file =
            BackupFile(likes = listOf(BackupTrack(source = "local", id = "5", title = "No está", artist = "Nadie", durationMs = 100_000)))
        assertEquals(BackupSummary(likes = 0, playlists = 0, missing = 1), backup().restore(file))
    }
}
