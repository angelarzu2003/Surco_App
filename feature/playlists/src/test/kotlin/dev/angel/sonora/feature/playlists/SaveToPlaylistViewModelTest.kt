package dev.angel.sonora.feature.playlists

import dev.angel.sonora.core.domain.model.AddToPlaylistResult
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.repository.PlaylistRepository
import dev.angel.sonora.core.testing.FakePlaylistRepository
import dev.angel.sonora.core.testing.MainDispatcherRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SaveToPlaylistViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val memory = FakePlaylistRepository()
    private val creating = CompletableDeferred<Unit>()
    private val added = mutableMapOf<PlaylistId, List<TrackId>>()
    private val repository = object : PlaylistRepository by memory {
        override suspend fun create(name: String, description: String): PlaylistId {
            creating.await()
            return memory.create(name, description)
        }

        override suspend fun addTracks(id: PlaylistId, trackIds: List<TrackId>, allowDuplicates: Boolean): AddToPlaylistResult {
            added[id] = trackIds
            return AddToPlaylistResult.Added(trackIds.size)
        }
    }

    @Test
    fun `closing the sheet right after creating the list does not leave it empty`() = runTest {
        val songs = listOf(TrackId(7), TrackId(8))
        val sheet = launch { SaveToPlaylistViewModel(repository).create("Viaje", "", songs) }
        runCurrent()
        sheet.cancel()
        creating.complete(Unit)
        sheet.join()

        assertEquals(listOf("Viaje"), memory.playlists.value.map { it.name })
        assertEquals(mapOf(memory.playlists.value.single().id to songs), added)
    }
}
