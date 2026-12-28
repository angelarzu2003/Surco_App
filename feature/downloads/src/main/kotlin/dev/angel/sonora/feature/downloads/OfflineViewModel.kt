package dev.angel.sonora.feature.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.DownloadState
import dev.angel.sonora.core.domain.model.DownloadStorage
import dev.angel.sonora.core.domain.model.Playlist
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.repository.DownloadStore
import dev.angel.sonora.core.domain.repository.DownloadedVideos
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.PlaylistRepository
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.domain.streaming.DownloadActivity
import dev.angel.sonora.core.domain.streaming.DownloadSpace
import dev.angel.sonora.core.domain.streaming.Downloader
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.withIndex
import kotlinx.coroutines.launch

/**
 * Biblioteca → Descargas: qué está listo para escuchar sin internet y qué se mantiene descargado solo. [ready] y
 * [pending] son canciones; [loading] mientras se lee todo por primera vez.
 */
data class OfflineUiState(
    val loading: Boolean = true,
    val ready: Int = 0,
    val readyBytes: Long = 0,
    val pending: Int = 0,
    /** Qué esperan las [pending]; null si alguna está bajando de verdad. */
    val waiting: DownloadActivity? = null,
    /** Descargas que fallaron (las de "Mantener descargado" se reintentan en el repaso diario). */
    val failed: Int = 0,
    val storage: DownloadStorage? = null,
    val streaming: StreamingSettings = StreamingSettings(),
    val likedCount: Int = 0,
    val playlists: List<Playlist> = emptyList(),
)

@HiltViewModel
class OfflineViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val downloads: DownloadStore,
    private val downloader: Downloader,
    space: DownloadSpace,
    library: LibraryRepository,
    playlists: PlaylistRepository,
    videos: DownloadedVideos,
) : ViewModel(screenScope()) {

    /** Videos descargados; null si los videos están apagados en Ajustes y no hay ninguno. */
    val videos: StateFlow<Int?> = combine(videos.observe(), settings.settings.map { it.showVideos }) { list, enabled ->
        list.size.takeIf { enabled || it > 0 }
    }.flowOn(Dispatchers.Default).keepTrying().stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /**
     * Todo se arma fuera del hilo de la pantalla: al abrir la pestaña se leen todas las descargas (dos veces: también
     * para el espacio), todos los Me gusta y el espacio libre del almacenamiento. Antes corría en el hilo principal
     * justo durante la animación de cambio de pestaña, y por eso se trababa al entrar a "Sin conexión" (hoy Biblioteca → Descargas).
     */
    val state: StateFlow<OfflineUiState> = combine(
        combine(downloads.observeAll(), downloader.activity.steady(), ::Pair),
        space.observe(),
        settings.settings.map { it.streaming },
        library.observeTracks(TrackFilter.Liked).map { it.size },
        // Una lista vacía no tiene nada que bajar.
        playlists.observePlaylists().map { lists -> lists.filter { it.trackCount > 0 } },
    ) { (items, activity), storage, streaming, liked, lists ->
        val done = items.filter { it.state == DownloadState.DONE }
        OfflineUiState(
            loading = false,
            ready = done.size,
            readyBytes = done.sumOf { it.downloadedBytes },
            pending = items.count { it.state == DownloadState.QUEUED || it.state == DownloadState.RUNNING },
            waiting = activity.takeIf { !it.running },
            failed = items.count { it.state == DownloadState.FAILED },
            storage = storage,
            streaming = streaming,
            likedCount = liked,
            playlists = lists,
        )
    }.flowOn(Dispatchers.Default).keepTrying().stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), OfflineUiState())

    /**
     * Vuelve a pedir todas las que fallaron. YouTube rechaza canciones por ratos (HTTP 403) y las que descargaste a mano
     * no se reintentaban solas: había que buscarlas una por una en "Descargadas".
     */
    fun retryFailed() {
        viewModelScope.launch(Dispatchers.Default) {
            val failed = downloads.observeAll().first().filter { it.state == DownloadState.FAILED }.map { it.track }
            if (failed.isNotEmpty()) downloader.enqueue(failed)
        }
    }

    fun keepTopPlayed(keep: Boolean) = update { it.copy(keepTopPlayed = keep).forgetDeleted(keep) }

    fun keepLiked(keep: Boolean) = update { it.copy(keepLiked = keep).forgetDeleted(keep) }

    fun keepWhileCharging(only: Boolean) = update { it.copy(keepWhileCharging = only) }

    fun keepPlaylist(id: Long, keep: Boolean) = update { current ->
        current.copy(keepPlaylists = if (keep) current.keepPlaylists + id else current.keepPlaylists - id).forgetDeleted(keep)
    }

    /** Encender algo es pedirlo completo: también lo que se había borrado. */
    private fun StreamingSettings.forgetDeleted(on: Boolean) = if (on) copy(keepExcept = emptySet()) else this

    private fun update(transform: (StreamingSettings) -> StreamingSettings) {
        viewModelScope.launch { settings.updateStreaming(transform) }
    }

    /** Entre una canción y la siguiente no baja ninguna por un instante: sin esta pausa el texto parpadearía. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun Flow<DownloadActivity>.steady(): Flow<DownloadActivity> = withIndex().transformLatest { (index, activity) ->
        if (index > 0 && !activity.running) delay(BETWEEN_SONGS_MS)
        emit(activity)
    }

    private companion object {
        const val BETWEEN_SONGS_MS = 1_500L
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
