package dev.angel.sonora.feature.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.AudioRoute
import dev.angel.sonora.core.domain.model.Authenticity
import dev.angel.sonora.core.domain.model.Feedback
import dev.angel.sonora.core.domain.model.Lyrics
import dev.angel.sonora.core.domain.model.PlaybackProgress
import dev.angel.sonora.core.domain.model.PlaybackState
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.RepeatMode
import dev.angel.sonora.core.domain.model.ResolvedStream
import dev.angel.sonora.core.domain.model.SleepTimer
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.playback.AudioRouteMonitor
import dev.angel.sonora.core.domain.playback.CastController
import dev.angel.sonora.core.domain.playback.CastDevice
import dev.angel.sonora.core.domain.playback.CastStatus
import dev.angel.sonora.core.domain.playback.PlaybackController
import dev.angel.sonora.core.domain.recommendation.TrackFeaturesStore
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.LyricsRepository
import dev.angel.sonora.core.domain.streaming.StreamResolver
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// Una función por control del reproductor (botones, gestos, letra, calidad): separarlas no aclararía nada.
@Suppress("TooManyFunctions")
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val controller: PlaybackController,
    private val library: LibraryRepository,
    private val resolver: StreamResolver,
    private val routeMonitor: AudioRouteMonitor,
    private val lyricsRepository: LyricsRepository,
    private val features: TrackFeaturesStore,
    private val cast: CastController,
) : ViewModel(screenScope()) {

    val state: StateFlow<PlaybackState> = controller.state
    val progress: Flow<PlaybackProgress> = controller.progress

    private val currentId = state.map { it.current?.trackId }.distinctUntilChanged()

    /** La canción actual con sus datos de archivo (para el indicador de calidad). */
    val currentTrack: StateFlow<Track?> = currentId
        .flatMapLatest { id -> id?.let(library::observeTrack) ?: flowOf(null) }
        .keepTrying()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /**
     * Lo que suena de verdad en una canción en línea (formato, bits, plan que respondió). Se vuelve a leer cuando
     * el reproductor reporta un formato nuevo, que es cuando ya se resolvió y empezó a cargar.
     */
    val stream: StateFlow<ResolvedStream?> = combine(currentTrack, state.map { it.format }.distinctUntilChanged()) { track, _ ->
        track?.takeIf { it.isRemote }?.let { RemoteTrack.parseUri(it.uri) }?.let { (source, id) -> resolver.lastServed(source, id) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /** La canción actual con la calidad real del stream (para el indicador "Opus · 160 kbps · Estándar"). */
    val displayTrack: StateFlow<Track?> = combine(currentTrack, stream) { track, stream -> track?.withStream(stream) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /**
     * Autenticidad del archivo actual con su corte espectral (solo sin pérdida: en un MP3 el corte es normal).
     * Null si aún no se analizó.
     */
    val authenticity: StateFlow<AuthenticityCheck?> = currentTrack
        .distinctUntilChangedBy { it?.id }
        .flatMapLatest { track ->
            flow {
                emit(null)
                if (track != null && track.codec.isLossless) {
                    emit(features.get(track.id)?.let { AuthenticityCheck(Authenticity.of(it), it.spectralCutoffHz) })
                }
            }
        }
        .keepTrying()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    val route: StateFlow<AudioRoute> = routeMonitor.route

    fun refreshRoute() = routeMonitor.refresh()

    /** Transmitir a la Xbox o la TV (DLNA). */
    val castStatus: StateFlow<CastStatus> = cast.status

    fun searchCastDevices() = cast.search()
    fun castTo(device: CastDevice) = cast.connect(device)
    fun castToBrowser() = cast.castToBrowser()
    fun stopCasting() = cast.disconnect()

    private val lyricsOpen = MutableStateFlow(false)

    /** "Buscar de nuevo": la canción para la que se pidió y cuántas veces (para que dos toques seguidos cuenten). */
    private val lyricsRetry = MutableStateFlow<Pair<TrackId?, Int>>(null to 0)

    /** La letra solo se busca mientras la vista de letra está abierta, y cambia sola con la canción. */
    val lyrics: StateFlow<LyricsUiState> = combine(
        lyricsOpen,
        currentTrack.distinctUntilChangedBy { it?.id },
        lyricsRetry,
    ) { open, track, retry -> Triple(open, track, retry.first != null && retry.first == track?.id) }
        .flatMapLatest { (open, track, force) ->
            when {
                !open -> flowOf(LyricsUiState.Hidden)

                track == null -> flowOf(LyricsUiState.NotFound)

                else -> flow {
                    emit(LyricsUiState.Loading)
                    val found = try {
                        if (force) lyricsRepository.refresh(track) else lyricsRepository.get(track)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (
                        @Suppress("TooGenericExceptionCaught") e: Exception,
                    ) {
                        Faults.note(ErrorCode.LYRICS_SEARCH, e)
                        null
                    }
                    emit(found?.let { LyricsUiState.Ready(it) } ?: LyricsUiState.NotFound)
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), LyricsUiState.Hidden)

    fun setLyricsOpen(open: Boolean) {
        lyricsOpen.value = open
    }

    fun retryLyrics() {
        val id = currentTrack.value?.id ?: return
        lyricsRetry.value = id to lyricsRetry.value.second + 1
    }

    val feedback: StateFlow<Feedback?> = currentId
        .flatMapLatest { id -> id?.let(library::observeFeedback) ?: flowOf(null) }
        .keepTrying()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    fun toggleLike() = toggle(Feedback.LIKE)

    /** "No me gusta" además salta a la siguiente, como en YouTube Music. */
    fun toggleDislike() {
        val wasDisliked = feedback.value == Feedback.DISLIKE
        toggle(Feedback.DISLIKE)
        if (!wasDisliked && state.value.hasNext) controller.skipNext()
    }

    private fun toggle(target: Feedback) {
        val id = state.value.current?.trackId ?: return
        val next = if (feedback.value == target) null else target
        viewModelScope.launch { library.setFeedback(id, next) }
    }

    fun togglePlayPause() = controller.togglePlayPause()
    fun skipNext() = controller.skipNext()
    fun skipPrevious() = controller.skipPrevious()

    /**
     * Deslizar la portada hacia la izquierda: siempre la canción anterior (el botón, pasados 3 s, vuelve al inicio de
     * la actual). En la primera de la cola va a la última si se repite todo; si no, vuelve al inicio.
     */
    fun swipeToPrevious() {
        val current = state.value
        when {
            current.currentIndex > 0 -> controller.playQueueItem(current.currentIndex - 1)
            current.repeatMode == RepeatMode.ALL && current.queue.size > 1 -> controller.playQueueItem(current.queue.lastIndex)
            else -> controller.seekTo(0)
        }
    }
    fun seekTo(positionMs: Long) = controller.seekTo(positionMs)
    fun toggleShuffle() = controller.toggleShuffle()
    fun cycleRepeatMode() = controller.cycleRepeatMode()
    fun playQueueItem(index: Int) = controller.playQueueItem(index)
    fun moveQueueItem(from: Int, to: Int) = controller.moveQueueItem(from, to)
    fun removeQueueItem(index: Int) = controller.removeQueueItem(index)
    fun setSpeed(speed: Float) = controller.setSpeed(speed)
    fun setSleepTimer(timer: SleepTimer?) = controller.setSleepTimer(timer)

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

data class AuthenticityCheck(val result: Authenticity, val cutoffHz: Float)

sealed interface LyricsUiState {
    data object Hidden : LyricsUiState
    data object Loading : LyricsUiState
    data class Ready(val lyrics: Lyrics) : LyricsUiState
    data object NotFound : LyricsUiState
}

internal fun Track.withStream(stream: ResolvedStream?): Track {
    val candidate = stream?.candidate ?: return this
    return copy(
        mimeType = candidate.mimeType ?: mimeType,
        bitrateKbps = candidate.bitrateKbps ?: bitrateKbps,
        sampleRateHz = candidate.sampleRateHz ?: sampleRateHz,
        bitDepth = candidate.bitDepth ?: bitDepth,
        sizeBytes = candidate.sizeBytes ?: sizeBytes,
    )
}
