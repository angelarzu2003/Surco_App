package dev.angel.sonora.feature.playlists

import androidx.lifecycle.SavedStateHandle
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.testing.FakePlaylistCoverStore
import dev.angel.sonora.core.testing.FakePlaylistLinkImporter
import dev.angel.sonora.core.testing.FakePlaylistRepository
import dev.angel.sonora.core.testing.FakePlaylistTransfer
import dev.angel.sonora.core.testing.MainDispatcherRule
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PlaylistDetailViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val id = PlaylistId(1)
    private val repository = FakePlaylistRepository()
    private val covers = FakePlaylistCoverStore()
    private val viewModel by lazy {
        PlaylistDetailViewModel(
            SavedStateHandle(mapOf(PLAYLIST_ID_ARG to 1L)),
            repository,
            covers,
            FakePlaylistTransfer(),
            FakePlaylistLinkImporter(),
        )
    }

    @Test
    fun `a readable image becomes the cover`() = runTest {
        assertTrue(viewModel.changeCover("content://picker/42"))
        assertEquals("file:///covers/1.jpg", repository.covers[id])
    }

    @Test
    fun `an unreadable image leaves the cover unchanged`() = runTest {
        covers.importResult = null
        assertFalse(viewModel.changeCover("content://picker/broken"))
        assertFalse(id in repository.covers)
    }

    @Test
    fun `removing the cover clears it and deletes the file`() {
        viewModel.removeCover()
        assertNull(repository.covers[id])
        assertEquals(listOf(id), covers.deleted)
    }
}
