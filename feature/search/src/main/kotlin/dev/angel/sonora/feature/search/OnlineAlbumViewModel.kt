package dev.angel.sonora.feature.search

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.SongFilter
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.repository.PlaylistRepository
import dev.angel.sonora.core.domain.streaming.Downloader
import dev.angel.sonora.core.domain.streaming.OnlineAlbum
import dev.angel.sonora.core.domain.streaming.OnlineAlbumDetail
import dev.angel.sonora.core.domain.streaming.OnlineBrowser
import dev.angel.sonora.core.domain.streaming.OnlineCatalog
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface OnlineAlbumState {
    data object Loading : OnlineAlbumState

    data class Loaded(val detail: OnlineAlbumDetail) : OnlineAlbumState

    data object Failed : OnlineAlbumState
}

enum class AlbumMessage { SAVED, DOWNLOADING, FAILED }

/**
 * Un álbum de YouTube Music abierto desde la búsqueda (ADR 0030). "Guardar" crea una lista con sus canciones en línea
 * (sin descargar) enlazada al álbum; "Descargar" hace lo mismo y además las descarga.
 */
@HiltViewModel
class OnlineAlbumViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val browser: OnlineBrowser,
    private val catalog: OnlineCatalog,
    private val playlists: PlaylistRepository,
    private val downloader: Downloader,
) : ViewModel(screenScope()) {

    /** Lo que ya se sabe desde la búsqueda: la cabecera aparece al instante mientras llegan las canciones. */
    val album = OnlineAlbum(
        url = savedState.get<String>(ARG_URL).orEmpty(),
        title = savedState.get<String>(ARG_TITLE).orEmpty(),
        artist = savedState.get<String>(ARG_ARTIST).orEmpty(),
        artworkUrl = savedState.get<String>(ARG_ARTWORK)?.takeIf { it.isNotBlank() },
    )

    private val _state = MutableStateFlow<OnlineAlbumState>(OnlineAlbumState.Loading)
    val state: StateFlow<OnlineAlbumState> = _state.asStateFlow()

    /** La lista de Sonora de este álbum, si ya se guardó. */
    val savedPlaylist: StateFlow<PlaylistId?> = playlists.observePlaylists()
        .map { all -> all.firstOrNull { it.sourceUrl == album.url }?.id }
        .keepTrying()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /** De a uno: tocar dos veces seguidas "Guardar" (o "Guardar" y "Descargar") creaba la lista dos veces. */
    private val saving = Mutex()

    private val _message = MutableStateFlow<AlbumMessage?>(null)
    val message: StateFlow<AlbumMessage?> = _message.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.value = OnlineAlbumState.Loading
        viewModelScope.launch {
            _state.value = try {
                val detail = browser.album(album.url)
                OnlineAlbumState.Loaded(detail.copy(tracks = SongFilter.remoteSongs(detail.tracks).ifEmpty { detail.tracks }))
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                Faults.note(ErrorCode.SEARCH_ALBUM, e)
                OnlineAlbumState.Failed
            }
        }
    }

    /** Las canciones guardadas (con id) para reproducirlas en aleatorio o descargarlas. */
    suspend fun savedTracks(): List<Track> {
        val detail = (state.value as? OnlineAlbumState.Loaded)?.detail ?: return emptyList()
        return catalog.save(detail.tracks)
    }

    fun save() = keep(download = false)

    fun download() = keep(download = true)

    private fun keep(download: Boolean) {
        val detail = (state.value as? OnlineAlbumState.Loaded)?.detail ?: return
        viewModelScope.launch {
            _message.value = try {
                // Termina aunque salgas del álbum: a medias quedaba una lista vacía o no empezaba ninguna descarga.
                withContext(NonCancellable) {
                    val tracks = catalog.save(detail.tracks)
                    saving.withLock { savePlaylist(detail, tracks) }
                    if (download) downloader.enqueue(tracks)
                }
                if (download) AlbumMessage.DOWNLOADING else AlbumMessage.SAVED
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                Faults.note(ErrorCode.SEARCH_ALBUM, e)
                AlbumMessage.FAILED
            }
        }
    }

    private suspend fun savePlaylist(detail: OnlineAlbumDetail, tracks: List<Track>) {
        if (playlists.observePlaylists().first().any { it.sourceUrl == album.url }) return
        val id = playlists.create(detail.album.title.ifBlank { album.title }, detail.album.artist)
        playlists.addTracks(id, tracks.map { it.id }, allowDuplicates = true)
        playlists.setSource(id, album.url)
    }

    fun onMessageShown() {
        _message.value = null
    }

    companion object {
        const val ARG_URL = "url"
        const val ARG_TITLE = "title"
        const val ARG_ARTIST = "artist"
        const val ARG_ARTWORK = "artwork"
        private const val STOP_TIMEOUT_MS = 5_000L
    }
}
