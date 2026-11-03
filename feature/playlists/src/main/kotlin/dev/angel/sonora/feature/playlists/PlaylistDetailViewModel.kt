package dev.angel.sonora.feature.playlists

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.model.Playlist
import dev.angel.sonora.core.domain.model.PlaylistEntry
import dev.angel.sonora.core.domain.model.PlaylistFormat
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.PlaylistSnapshot
import dev.angel.sonora.core.domain.repository.PlaylistCoverStore
import dev.angel.sonora.core.domain.repository.PlaylistLinkImporter
import dev.angel.sonora.core.domain.repository.PlaylistRepository
import dev.angel.sonora.core.domain.repository.PlaylistTransfer
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PlaylistDetailUiState(
    val loading: Boolean = true,
    val playlist: Playlist? = null,
    val entries: List<PlaylistEntry> = emptyList(),
)

@HiltViewModel
class PlaylistDetailViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repository: PlaylistRepository,
    private val coverStore: PlaylistCoverStore,
    private val transfer: PlaylistTransfer,
    private val linkImporter: PlaylistLinkImporter,
) : ViewModel() {

    private val id = PlaylistId(checkNotNull(savedState.get<Long>(PLAYLIST_ID_ARG)))

    val uiState: StateFlow<PlaylistDetailUiState> =
        combine(repository.observePlaylist(id), repository.observeEntries(id)) { playlist, entries ->
            PlaylistDetailUiState(loading = false, playlist = playlist, entries = entries)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), PlaylistDetailUiState())

    /** Deja una sola vez cada canción (la primera); devuelve cuántas repetidas quitó. */
    suspend fun removeDuplicates(): Int {
        val entries = repository.getEntries(id)
        val repeated = entries.groupBy { it.track.id }.values.flatMap { it.drop(1) }
        repeated.forEach { repository.removeEntry(id, it.entryId) }
        return repeated.size
    }

    /** Vuelve a leer la lista de YouTube Music o Spotify y agrega las nuevas; null si no se pudo leer. */
    suspend fun refreshFromLink(): Int? = try {
        linkImporter.refresh(id)
    } catch (e: CancellationException) {
        throw e
    } catch (
        @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
    ) {
        null
    }

    /** Escribe la lista en el archivo elegido; null si falló. */
    suspend fun export(format: PlaylistFormat, uri: String): Int? = try {
        transfer.export(id, format, uri)
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }

    fun move(entryId: Long, toIndex: Int) {
        viewModelScope.launch { repository.moveEntry(id, entryId, toIndex) }
    }

    fun update(name: String, description: String) {
        if (name.isBlank()) return
        viewModelScope.launch { repository.update(id, name, description) }
    }

    /** Devuelve false si la imagen no se pudo leer. */
    suspend fun changeCover(sourceUri: String): Boolean {
        val stored = coverStore.import(id, sourceUri) ?: return false
        repository.setCover(id, stored)
        return true
    }

    fun removeCover() {
        viewModelScope.launch {
            repository.setCover(id, null)
            coverStore.delete(id)
        }
    }

    suspend fun remove(entryId: Long): PlaylistEntry? = repository.removeEntry(id, entryId)

    suspend fun delete(): PlaylistSnapshot? = repository.delete(id)

    /**
     * Las acciones de "Deshacer" no usan viewModelScope: el aviso puede seguir visible
     * después de cerrar esta pantalla, y la app las ejecuta en su propio scope.
     */
    fun undoRemove(entry: PlaylistEntry): suspend () -> Unit = { repository.restoreEntry(id, entry) }

    fun undoDelete(snapshot: PlaylistSnapshot): suspend () -> Unit = { repository.restore(snapshot) }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
