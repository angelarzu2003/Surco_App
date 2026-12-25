package dev.angel.sonora.core.data.importer

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.model.ImportedPlay
import dev.angel.sonora.core.domain.model.PlayEvent
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.repository.ExportImportError
import dev.angel.sonora.core.domain.repository.ExportImportState
import dev.angel.sonora.core.domain.repository.ExportService
import dev.angel.sonora.core.domain.repository.PlaybackHistoryRepository
import dev.angel.sonora.core.domain.repository.SongFinder
import dev.angel.sonora.core.domain.repository.SongPreview
import dev.angel.sonora.core.testing.FakeLibraryRepository
import dev.angel.sonora.core.testing.FakeNetworkStatus
import dev.angel.sonora.core.testing.FakeOnlineCatalog
import dev.angel.sonora.core.testing.FakePlaylistRepository
import dev.angel.sonora.core.testing.testTrack
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/** Traer listas de otra app: lo que ya se tiene se usa, lo que falta se busca en línea. */
@RunWith(AndroidJUnit4::class)
class DefaultServiceExportImporterTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val library = FakeLibraryRepository().apply { tracks.value = listOf(testTrack(1, "Luz de neón", "Faros")) }
    private val playlists = FakePlaylistRepository()

    /** Encuentra todo menos "No existe"; [gate]: la búsqueda espera a que se abra. */
    private val finder = object : SongFinder {
        val asked = mutableListOf<String>()
        var gate: CompletableDeferred<Unit>? = null

        /** YouTube no contesta: a nada, o solo a [failsFor]. */
        var blocked = false
        var failsFor: String? = null

        override suspend fun find(title: String, artist: String, durationMs: Long): RemoteTrack? {
            asked += "$artist - $title"
            gate?.await()
            if (blocked || title == failsFor) throw java.io.IOException("bloqueado")
            return if (title == "No existe") null else RemoteTrack(TrackSource.YOUTUBE, "id-$title", title, artist, durationMs = 1)
        }

        override suspend fun describe(youtubeId: String): RemoteTrack? = null
    }

    private fun TestScope.importer(online: Boolean = true) = DefaultServiceExportImporter(
        ApplicationProvider.getApplicationContext(),
        finder,
        FakeOnlineCatalog(),
        playlists,
        library,
        object : PlaybackHistoryRepository {
            override suspend fun record(event: PlayEvent) = Unit
            override suspend fun importPlays(plays: List<ImportedPlay>) = plays.size
        },
        FakeNetworkStatus(online),
        this,
        StandardTestDispatcher(testScheduler),
    )

    private fun file(name: String, text: String): String =
        android.net.Uri.fromFile(folder.newFile(name).apply { writeText(text) }).toString()

    private fun pandora() = file(
        "My Pandora Library.csv",
        "Track name,Artist name,Album,Playlist name,Type,ISRC\n" +
            "Luz de neon,FAROS,,Para correr,Playlist,\n" +
            "Marea alta,Faros,,Para correr,Playlist,\n" +
            "No existe,Nadie,,Para correr,Playlist,\n" +
            "Ruta 66,Los Viajeros,,Viaje,Playlist,\n" +
            "Marea alta,Faros,,My Thumbs Up,Playlist,\n",
    )

    @Test
    fun `the lists of pandora are offered and only the songs that are missing are searched online`() = runTest {
        val importer = importer()
        importer.start(pandora())
        advanceUntilIdle()

        val choosing = importer.state.value as ExportImportState.Choosing
        assertEquals(ExportService.OTHER, choosing.service)
        assertEquals(listOf("Para correr", "Viaje"), choosing.playlists.map { it.name })
        assertEquals(1, choosing.liked)
        // Ver una lista no gasta búsquedas: el archivo ya dice qué trae.
        assertEquals(SongPreview("Luz de neon", "FAROS"), importer.preview(0).first())
        assertEquals(emptyList<String>(), finder.asked)

        importer.confirm(setOf(0), liked = true)
        advanceUntilIdle()

        assertEquals(listOf("Faros - Marea alta", "Nadie - No existe"), finder.asked)
        val list = playlists.playlists.value.single()
        assertEquals("Para correr", list.name)
        assertEquals(2, playlists.added.getValue(list.id).size)
        assertEquals("la del teléfono, no otra copia en línea", TrackId(1), playlists.added.getValue(list.id).first())
        val done = importer.state.value as ExportImportState.Done
        assertEquals(listOf(1, 2, 3, 1), listOf(done.playlists, done.songs, done.total, done.liked))
        assertEquals(list.id, done.playlistId)
    }

    @Test
    fun `a file with a single list is imported without asking`() = runTest {
        val importer = importer()
        val m3u = "#EXTM3U\n#EXTINF:215,Faros - Luz de neón\n/x/1.flac\n#EXTINF:90,Faros - Otra\n/x/2.flac\n/x/suelta.mp3\n"
        importer.start(file("Viaje.m3u8", m3u))
        advanceUntilIdle()

        val done = importer.state.value as ExportImportState.Done
        assertEquals("Viaje", playlists.playlists.value.single().name)
        assertEquals(2 to 3, done.songs to done.total)
        assertEquals("sin artista no se busca: saldría cualquier cosa", listOf("Faros - Otra"), finder.asked)
    }

    /** Visto en el emulador el 25/12: con YouTube bloqueado decía que el archivo no traía canciones. */
    @Test
    fun `when youtube does not answer the file is not blamed, and it stops insisting`() = runTest {
        finder.blocked = true
        val importer = importer()
        val songs = List(100) { "Canción $it,Faros" }
        importer.start(file("Larga.csv", "title,artist\n${songs.joinToString("\n")}\n"))
        advanceUntilIdle()
        assertEquals(ExportImportState.Failed(ExportImportError.SEARCH_FAILED), importer.state.value)
        assertEquals(12, finder.asked.size)

        importer.reset()
        importer.start(file("Con una mía.csv", "title,artist\nLuz de neón,Faros\nMarea alta,Faros\n"))
        advanceUntilIdle()
        val done = importer.state.value as ExportImportState.Done
        assertEquals("la del teléfono sí entra", 1 to 2, done.songs to done.total)
        assertTrue("y se dice que faltan", done.unanswered)
    }

    @Test
    fun `one search that fails halfway is told too, one song that does not exist is not`() = runTest {
        val importer = importer()
        val list = "title,artist\nUna,Faros\nOtra,Faros\nNo existe,Nadie\nLa última,Faros\n"
        importer.start(file("Bien.csv", list))
        advanceUntilIdle()
        assertFalse((importer.state.value as ExportImportState.Done).unanswered)

        importer.reset()
        finder.failsFor = "Otra"
        importer.start(file("A medias.csv", list))
        advanceUntilIdle()
        val done = importer.state.value as ExportImportState.Done
        assertEquals(2 to 4, done.songs to done.total)
        assertTrue(done.unanswered)
    }

    @Test
    fun `without internet the songs of the phone are still imported`() = runTest {
        val importer = importer(online = false)
        importer.start(file("Viaje.csv", "title,artist\nLuz de neón,Faros\nMarea alta,Faros\n"))
        advanceUntilIdle()
        val done = importer.state.value as ExportImportState.Done
        assertEquals(1 to 2, done.songs to done.total)
        assertTrue("se dice que la otra no se buscó", done.unanswered)

        importer.reset()
        importer.start(file("Nada.csv", "title,artist\nMarea alta,Faros\n"))
        advanceUntilIdle()
        assertEquals(ExportImportState.Failed(ExportImportError.OFFLINE), importer.state.value)
        assertEquals(emptyList<String>(), finder.asked)
    }

    @Test
    fun `cancelling halfway leaves nothing behind and another file can be picked`() = runTest {
        finder.gate = CompletableDeferred()
        val importer = importer()
        importer.start(file("Larga.csv", "title,artist\n" + (1..50).joinToString("\n") { "Canción $it,Faros" }))
        testScheduler.runCurrent()
        assertTrue(importer.state.value is ExportImportState.Matching)

        importer.cancel()
        advanceUntilIdle()
        assertEquals(ExportImportState.Idle, importer.state.value)
        assertEquals("no siguió buscando", 4, finder.asked.size)
        assertTrue(playlists.playlists.value.isEmpty())

        finder.gate = null
        importer.start(file("Corta.csv", "title,artist\nMarea alta,Faros\n"))
        advanceUntilIdle()
        assertEquals("Corta", playlists.playlists.value.single().name)
    }

    @Test
    fun `a file that is not a list of songs says so`() = runTest {
        val importer = importer()
        importer.start(file("contactos.csv", "Nombre,Teléfono\nAna,123\n"))
        advanceUntilIdle()
        assertEquals(ExportImportState.Failed(ExportImportError.NOT_AN_EXPORT), importer.state.value)
    }
}
