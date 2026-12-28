package dev.angel.sonora.feature.playlists

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.nullOnFault
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.AddToPlaylistResult
import dev.angel.sonora.core.domain.model.Mix
import dev.angel.sonora.core.domain.model.Playlist
import dev.angel.sonora.core.domain.model.PlaylistEntry
import dev.angel.sonora.core.domain.model.PlaylistFormat
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.PlaylistSnapshot
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.recommendation.IaModels
import dev.angel.sonora.core.domain.recommendation.RecommendationAlgorithm
import dev.angel.sonora.core.domain.recommendation.Recommender
import dev.angel.sonora.core.domain.repository.PlaylistCoverStore
import dev.angel.sonora.core.domain.repository.PlaylistLinkImporter
import dev.angel.sonora.core.domain.repository.PlaylistRepository
import dev.angel.sonora.core.domain.repository.PlaylistTransfer
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** "Sugerir canciones" (mejora 5.3 de la IA): buscando, sin datos suficientes o las sugerencias con las ya agregadas. */
sealed interface SuggestionsState {
    data object Loading : SuggestionsState

    data object NotEnough : SuggestionsState

    data class Ready(val mix: Mix, val added: Set<TrackId> = emptySet()) : SuggestionsState
}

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
    private val recommender: Recommender,
    iaModels: IaModels,
) : ViewModel(screenScope()) {

    /** "Sugerir canciones" solo con la IA de recomendaciones elegida (sin ella no hay de dónde sacarlas). */
    val canSuggest: StateFlow<Boolean> = iaModels.state.map { it.algorithm != RecommendationAlgorithm.CURRENT }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), false)

    private val _suggestions = MutableStateFlow<SuggestionsState?>(null)

    /** null = la hoja de sugerencias está cerrada. */
    val suggestions: StateFlow<SuggestionsState?> = _suggestions.asStateFlow()
    private var suggesting: Job? = null

    fun suggest() {
        suggesting?.cancel()
        _suggestions.value = SuggestionsState.Loading
        suggesting = viewModelScope.launch {
            val mix = nullOnFault(ErrorCode.PLAYLIST_SUGGESTIONS) {
                val playlist = repository.observePlaylist(id).first()
                recommender.playlistSuggestions(playlist?.name.orEmpty(), repository.getEntries(id).map { it.track })
            }
            _suggestions.value = if (mix == null || mix.items.isEmpty()) SuggestionsState.NotEnough else SuggestionsState.Ready(mix)
        }
    }

    fun closeSuggestions() {
        suggesting?.cancel()
        _suggestions.value = null
    }

    /** Agrega a la lista (lo mismo que "Guardar en lista") las sugerencias elegidas que no se agregaron todavía. */
    fun addSuggestions(tracks: List<Track>) {
        val ready = _suggestions.value as? SuggestionsState.Ready ?: return
        val ids = tracks.map { it.id }.filterNot { it in ready.added }
        if (ids.isEmpty()) return
        _suggestions.value = ready.copy(added = ready.added + ids)
        viewModelScope.launch {
            val result = repository.addTracks(id, ids, allowDuplicates = false)
            // Si alguna ya entró por otro lado (al ponerse al día con su enlace), no se agregó ninguna: van solo las que faltan.
            val present = (result as? AddToPlaylistResult.Duplicates)?.duplicateTrackIds ?: return@launch
            repository.addTracks(id, ids.filterNot { it in present }, allowDuplicates = false)
        }
    }

    private val id = PlaylistId(checkNotNull(savedState.get<Long>(PLAYLIST_ID_ARG)))

    val uiState: StateFlow<PlaylistDetailUiState> =
        combine(repository.observePlaylist(id), repository.observeEntries(id)) { playlist, entries ->
            PlaylistDetailUiState(loading = false, playlist = playlist, entries = entries)
        }.keepTrying().stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), PlaylistDetailUiState())

    /** Deja una sola vez cada canción (la primera); devuelve cuántas repetidas quitó. */
    suspend fun removeDuplicates(): Int {
        val entries = repository.getEntries(id)
        val repeated = entries.groupBy { it.track.id }.values.flatMap { it.drop(1) }
        withContext(NonCancellable) { repeated.forEach { repository.removeEntry(id, it.entryId) } }
        return repeated.size
    }

    /** Vuelve a leer la lista de YouTube Music o Spotify y agrega las nuevas; null si no se pudo leer. */
    suspend fun refreshFromLink(): Int? = nullOnFault(ErrorCode.PLAYLIST_REFRESH) { linkImporter.refresh(id) }

    /** Escribe la lista en el archivo elegido; null si falló. */
    suspend fun export(format: PlaylistFormat, uri: String): Int? =
        nullOnFault(ErrorCode.PLAYLIST_EXPORT) { transfer.export(id, format, uri) }

    fun move(entryId: Long, toIndex: Int) {
        viewModelScope.launch { repository.moveEntry(id, entryId, toIndex) }
    }

    fun update(name: String, description: String) {
        if (name.isBlank()) return
        viewModelScope.launch { repository.update(id, name, description) }
    }

    /** Devuelve false si la imagen no se pudo leer. Termina aunque salgas: la anterior ya se borró y quedaba sin ninguna. */
    suspend fun changeCover(sourceUri: String): Boolean = withContext(NonCancellable) {
        val stored = coverStore.import(id, sourceUri) ?: return@withContext false
        repository.setCover(id, stored)
        true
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
