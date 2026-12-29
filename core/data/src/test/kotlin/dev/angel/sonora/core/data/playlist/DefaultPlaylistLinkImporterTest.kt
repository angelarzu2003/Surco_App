package dev.angel.sonora.core.data.playlist

import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.repository.LinkImportError
import dev.angel.sonora.core.domain.repository.LinkImportState
import dev.angel.sonora.core.domain.repository.LinkedPlaylist
import dev.angel.sonora.core.domain.repository.PlaylistLinkReader
import dev.angel.sonora.core.testing.FakeNetworkStatus
import dev.angel.sonora.core.testing.FakeOnlineCatalog
import dev.angel.sonora.core.testing.FakePlaylistRepository
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultPlaylistLinkImporterTest {

    private val playlists = FakePlaylistRepository()
    private val progress = mutableListOf<LinkImportState>()

    /** Las listas que quedaron para terminarse más tarde. */
    private val later = mutableListOf<PlaylistId>()
    private var keepsSource = true

    /**
     * Entiende "https://lista/…": "privada" falla; las demás traen 2 de 3 canciones. En "cortada" la tercera falta porque YouTube
     * dejó de contestar, y en "muda" no contestó desde el principio.
     */
    private val reader = object : PlaylistLinkReader {
        override val keepsSource get() = this@DefaultPlaylistLinkImporterTest.keepsSource

        override fun supports(link: String) = link.startsWith("https://lista/")

        override suspend fun read(link: String, have: List<Track>, onProgress: suspend (done: Int, total: Int) -> Unit): LinkedPlaylist {
            if (link.endsWith("privada")) throw IOException("privada")
            if (link.endsWith("muda")) return LinkedPlaylist(name = "muda", found = emptyList(), total = 3, unanswered = true)
            onProgress(1, 3)
            onProgress(3, 3)
            val songs = listOf("v1" to "Glimpse of Us", "v2" to "Run").map { (id, title) ->
                RemoteTrack(TrackSource.YOUTUBE, id, title, "Joji", durationMs = 200_000)
            }
            return LinkedPlaylist(name = "pato", found = songs, total = 3, unanswered = link.endsWith("cortada"))
        }
    }

    private fun TestScope.importer(online: Boolean = true) =
        DefaultPlaylistLinkImporter(setOf(reader), FakeOnlineCatalog(), playlists, FakeNetworkStatus(online), later::add, this)

    @Test
    fun `a playlist link becomes a Sonora playlist with the songs that were found`() = runTest {
        val importer = importer()
        backgroundScope.launchCollect(importer)
        importer.start(importer.findLink("Escucha esta lista: https://lista/pato.")!!)
        advanceUntilIdle()

        val done = importer.state.value as LinkImportState.Done
        assertEquals(listOf("Glimpse of Us", "Run"), done.tracks.map { it.title })
        assertEquals(2 to 3, done.matched to done.total)
        assertEquals("pato", playlists.playlists.value.single().name)
        assertEquals(true, progress.any { it == LinkImportState.Matching(1, 3) })
        assertEquals("la que falta no existe: no hay nada que esperar", false to emptyList<PlaylistId>(), done.moreLater to later)
    }

    @Test
    fun `a list YouTube left halfway comes in with what there is and is finished later`() = runTest {
        val importer = importer()
        importer.start("https://lista/cortada")
        advanceUntilIdle()

        val done = importer.state.value as LinkImportState.Done
        assertEquals(2 to true, done.matched to done.moreLater)
        assertEquals(listOf(done.playlistId), later)
    }

    @Test
    fun `without its link nobody can finish it, so nothing is promised`() = runTest {
        keepsSource = false
        val importer = importer()
        importer.start("https://lista/cortada")
        advanceUntilIdle()

        assertEquals(false, (importer.state.value as LinkImportState.Done).moreLater)
        assertEquals(emptyList<PlaylistId>(), later)
    }

    @Test
    fun `a second link shared before the first one ends waits for it, and both lists stay`() = runTest {
        val importer = importer()
        importer.start("https://lista/pato")
        importer.start("https://lista/ganso")
        advanceUntilIdle()

        assertEquals(2, playlists.playlists.value.size)
        assertTrue(importer.state.value is LinkImportState.Done)
    }

    @Test
    fun `two taps on the same link make one list, and asking for it again later makes another`() = runTest {
        val importer = importer()
        importer.start("https://lista/pato")
        importer.start("https://lista/pato")
        advanceUntilIdle()
        assertEquals(1, playlists.playlists.value.size)

        importer.start("https://lista/pato")
        advanceUntilIdle()
        assertEquals(2, playlists.playlists.value.size)
    }

    @Test
    fun `other links, no connection and private playlists say why`() = runTest {
        val importer = importer()
        assertNull(importer.findLink("mira https://otra.app/cosa"))
        importer.start("https://otra.app/cosa")
        assertEquals(LinkImportState.Failed(LinkImportError.UNSUPPORTED), importer.state.value)

        importer.start("https://lista/privada")
        advanceUntilIdle()
        assertEquals(LinkImportState.Failed(LinkImportError.UNREADABLE), importer.state.value)

        importer.start("https://lista/muda")
        advanceUntilIdle()
        assertEquals("no es que la lista sea privada", LinkImportState.Failed(LinkImportError.BUSY), importer.state.value)

        val offline = importer(online = false)
        offline.start("https://lista/pato")
        assertEquals(LinkImportState.Failed(LinkImportError.OFFLINE), offline.state.value)
        assertEquals(emptyList<Any>(), playlists.playlists.value)
    }

    private fun CoroutineScope.launchCollect(importer: DefaultPlaylistLinkImporter) {
        launch(UnconfinedTestDispatcher()) { importer.state.collect { progress += it } }
    }
}
