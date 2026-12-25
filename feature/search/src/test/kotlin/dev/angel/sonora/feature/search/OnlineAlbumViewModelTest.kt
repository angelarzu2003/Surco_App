package dev.angel.sonora.feature.search

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.repository.PlaylistRepository
import dev.angel.sonora.core.domain.streaming.Downloader
import dev.angel.sonora.core.domain.streaming.OnlineAlbum
import dev.angel.sonora.core.testing.FakeOnlineBrowser
import dev.angel.sonora.core.testing.FakeOnlineCatalog
import dev.angel.sonora.core.testing.FakePlaylistRepository
import dev.angel.sonora.core.testing.MainDispatcherRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class OnlineAlbumViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val url = "https://www.youtube.com/playlist?list=OLAK5uy_nectar"
    private val browser = FakeOnlineBrowser().apply {
        albums = listOf(OnlineAlbum(url, "Nectar", "Joji"))
        albumTracks = listOf(
            RemoteTrack(TrackSource.YOUTUBE, "v1", "Ew", "Joji", durationMs = 207_000),
            RemoteTrack(TrackSource.YOUTUBE, "v2", "Intro", "Joji", durationMs = 20_000),
            RemoteTrack(TrackSource.YOUTUBE, "v3", "Gimme Love", "Joji", durationMs = 214_000),
        )
    }
    private val catalog = FakeOnlineCatalog()
    private val memory = FakePlaylistRepository()

    /** Mientras no se complete, crear la lista espera (la base está ocupada). */
    private var creating: CompletableDeferred<Unit>? = null
    private val playlists = object : PlaylistRepository by memory {
        override suspend fun create(name: String, description: String): PlaylistId {
            creating?.await()
            return memory.create(name, description)
        }
    }
    private val downloaded = mutableListOf<Track>()
    private val downloader = object : Downloader {
        override suspend fun enqueue(tracks: List<Track>, preferred: StreamCandidate?) {
            downloaded += tracks
        }
        override suspend fun remove(track: Track) = Unit
    }

    private fun viewModel() = OnlineAlbumViewModel(
        SavedStateHandle(mapOf(OnlineAlbumViewModel.ARG_URL to url, OnlineAlbumViewModel.ARG_TITLE to "Nectar")),
        browser,
        catalog,
        playlists,
        downloader,
    )

    @Test
    fun `the album opens with its songs, without the short interludes`() = runTest {
        val state = viewModel().state.value as OnlineAlbumState.Loaded
        assertEquals(listOf("Ew", "Gimme Love"), state.detail.tracks.map { it.title })
    }

    @Test
    fun `saving creates one playlist linked to the album, without downloading`() = runTest {
        val model = viewModel()
        model.save()
        model.save()
        val lists = playlists.observePlaylists().first()
        assertEquals("guardar dos veces no la repite", listOf("Nectar"), lists.map { it.name })
        assertEquals(url, lists.single().sourceUrl)
        assertTrue(downloaded.isEmpty())
        assertEquals(AlbumMessage.SAVED, model.message.value)
    }

    @Test
    fun `two quick taps save one playlist and the download still goes ahead`() = runTest {
        creating = CompletableDeferred()
        val model = viewModel()
        model.save()
        model.download()
        creating?.complete(Unit)

        assertEquals(listOf("Nectar"), playlists.observePlaylists().first().map { it.name })
        assertEquals(listOf("Ew", "Gimme Love"), downloaded.map { it.title })
    }

    @Test
    fun `leaving the album right after tapping download still saves and downloads it`() = runTest {
        creating = CompletableDeferred()
        val model = viewModel()
        model.download()
        model.viewModelScope.cancel()
        creating?.complete(Unit)

        assertEquals(listOf("Nectar"), playlists.observePlaylists().first().map { it.name })
        assertEquals(listOf("Ew", "Gimme Love"), downloaded.map { it.title })
    }

    @Test
    fun `downloading also saves the playlist`() = runTest {
        val model = viewModel()
        model.download()
        assertEquals(listOf("Ew", "Gimme Love"), downloaded.map { it.title })
        assertEquals(listOf("Nectar"), playlists.observePlaylists().first().map { it.name })
        assertEquals(AlbumMessage.DOWNLOADING, model.message.value)
    }

    @Test
    fun `a failure can be retried`() = runTest {
        browser.fails = true
        val model = viewModel()
        assertEquals(OnlineAlbumState.Failed, model.state.value)
        browser.fails = false
        model.load()
        assertTrue(model.state.value is OnlineAlbumState.Loaded)
    }
}
