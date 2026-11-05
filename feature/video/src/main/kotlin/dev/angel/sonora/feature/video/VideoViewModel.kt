package dev.angel.sonora.feature.video

import android.content.Context
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.model.AudioKind
import dev.angel.sonora.core.domain.model.SkipCategory
import dev.angel.sonora.core.domain.model.SkipSegment
import dev.angel.sonora.core.domain.model.VideoAudio
import dev.angel.sonora.core.domain.model.VideoDetails
import dev.angel.sonora.core.domain.model.VideoDownloadRequest
import dev.angel.sonora.core.domain.model.VideoResult
import dev.angel.sonora.core.domain.model.VideoStream
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.domain.repository.SkipSegments
import dev.angel.sonora.core.domain.repository.VideoDownloads
import dev.angel.sonora.core.domain.repository.VideoHistory
import dev.angel.sonora.core.domain.repository.VideoSource
import dev.angel.sonora.engine.video.DeviceDecoders
import dev.angel.sonora.engine.video.SponsorSkipper
import dev.angel.sonora.engine.video.VideoPlaybackService
import dev.angel.sonora.engine.video.VideoPlayerHolder
import dev.angel.sonora.engine.video.VideoQualities
import dev.angel.sonora.engine.video.VideoSources
import dev.angel.sonora.engine.video.autoHeight
import dev.angel.sonora.engine.video.download.DownloadOption
import dev.angel.sonora.feature.video.R
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class VideoUiState(
    /** Id del video abierto; null = se ve la búsqueda. */
    val opened: String? = null,
    val details: VideoDetails? = null,
    val loading: Boolean = false,
    val failed: Boolean = false,
    /** Calidades que el teléfono puede reproducir, de mayor a menor. */
    val qualities: List<VideoStream> = emptyList(),
    /** La que se está viendo (null: el video solo trae una, p. ej. en vivo). */
    val quality: VideoStream? = null,
    /** true si la eligió la app (según la conexión), false si la eligió el usuario. */
    val auto: Boolean = true,
    /** La pista de sonido: la original, salvo que se elija un doblaje en la hoja de opciones. */
    val audio: VideoAudio? = null,
    /** Tramos de SponsorBlock de este video (se marcan en la barra de tiempo). */
    val segments: List<SkipSegment> = emptyList(),
    /** Aviso corto sobre el video (se saltó un patrocinio, se siguió donde se quedó…). */
    val notice: VideoNotice? = null,
    /** Se empezó donde se había quedado: se ofrece "Desde el inicio". */
    val resumedFromMs: Long? = null,
    /** Seguir sonando con la pantalla apagada (ajuste guardado). */
    val backgroundAudio: Boolean = false,
)

/** Avisos sobre el video. [id] distingue dos avisos iguales seguidos (para volver a mostrarlo). */
sealed interface VideoNotice {
    val id: Long

    data class Skipped(val category: SkipCategory, override val id: Long = System.nanoTime()) : VideoNotice

    data class Resumed(val positionMs: Long, override val id: Long = System.nanoTime()) : VideoNotice

    data class DownloadStarted(override val id: Long = System.nanoTime()) : VideoNotice
}

/**
 * Ver un video. El reproductor es de toda la app ([VideoPlayerHolder]): girar el teléfono, la ventana flotante o
 * apagar la pantalla no lo cortan. Guarda cada pocos segundos hasta dónde se vio ("Seguir viendo").
 */
@OptIn(UnstableApi::class)
@HiltViewModel
class VideoViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val source: VideoSource,
    private val skipSegments: SkipSegments,
    private val settings: SettingsRepository,
    private val history: VideoHistory,
    private val downloads: VideoDownloads,
    private val holder: VideoPlayerHolder,
) : ViewModel() {

    private val _state = MutableStateFlow(VideoUiState())
    val state: StateFlow<VideoUiState> = _state.asStateFlow()

    val player: ExoPlayer get() = holder.player

    private val decoders = DeviceDecoders()
    private val sources = VideoSources(holder) { subtitle ->
        if (subtitle.autoGenerated) context.getString(R.string.videos_subtitles_auto, subtitle.label) else subtitle.label
    }

    /** Si el video no arranca, se prueba lo siguiente (ver [VideoSources]). */
    private val attempts = ArrayDeque<() -> MediaSource>()

    /** La altura que eligió el usuario; se mantiene para los siguientes videos. null = automática. */
    private var preferredHeight: Int? = null
    private var openJob: Job? = null

    /** Guardar el avance al cerrar sigue aunque la pantalla ya no exista (viewModelScope ya está cancelado). */
    private val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val errors = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            if (!tryNext(player.currentPosition)) _state.update { it.copy(failed = true) }
        }
    }

    private val skipper = SponsorSkipper(player) { segment ->
        _state.update { it.copy(notice = VideoNotice.Skipped(segment.category)) }
    }

    init {
        player.addListener(errors)
        viewModelScope.launch {
            settings.settings.map { it.videoBackgroundAudio }.distinctUntilChanged().collect { enabled ->
                _state.update { it.copy(backgroundAudio = enabled) }
            }
        }
        viewModelScope.launch {
            while (isActive) {
                delay(SAVE_EVERY_MS)
                if (player.isPlaying) saveProgress()
            }
        }
    }

    fun open(id: String) {
        saveProgress()
        openJob?.cancel()
        player.stop()
        player.clearMediaItems()
        skipper.clear()
        _state.update { VideoUiState(opened = id, loading = true, backgroundAudio = it.backgroundAudio) }
        openJob = viewModelScope.launch {
            launch { loadSegments(id) }
            val details = attempt { source.details(id) }
            if (details == null) {
                _state.update { it.copy(loading = false, failed = true) }
                return@launch
            }
            val options = withContext(Dispatchers.Default) { VideoQualities.options(details.streams, decoders::canPlay) }
            val chosen = preferredHeight?.let { VideoQualities.closest(options, it) } ?: VideoQualities.auto(options, autoHeight(context))
            // En vivo no hay "seguir donde lo dejaste": siempre se entra a lo que se transmite ahora.
            val resume = history.position(id)?.takeIf { details.durationMs > 0 && it < details.durationMs }
            _state.update {
                it.copy(
                    details = details,
                    loading = false,
                    qualities = options,
                    quality = chosen,
                    auto = preferredHeight == null,
                    audio = details.audio,
                    resumedFromMs = resume,
                    notice = resume?.let { position -> VideoNotice.Resumed(position) },
                )
            }
            play(details, chosen, resume ?: 0)
            loadOriginalText(details)
        }
    }

    fun retry() {
        state.value.opened?.let(::open)
    }

    /** Calidad (null = automática) y pista de sonido; sigue desde el mismo segundo. */
    fun choose(stream: VideoStream?, audio: VideoAudio? = state.value.audio) {
        val details = state.value.details ?: return
        preferredHeight = stream?.height
        val chosen = stream ?: VideoQualities.auto(state.value.qualities, autoHeight(context))
        _state.update { it.copy(quality = chosen, auto = stream == null, audio = audio, failed = false) }
        play(details, chosen, player.currentPosition)
    }

    /** Ir a un momento (capítulos, "Desde el inicio"). */
    fun seekTo(positionMs: Long) {
        player.seekTo(positionMs)
        _state.update { it.copy(resumedFromMs = null) }
    }

    fun dismissNotice() = _state.update { it.copy(notice = null) }

    fun setBackgroundAudio(enabled: Boolean) {
        viewModelScope.launch { settings.setVideoBackgroundAudio(enabled) }
    }

    fun download(option: DownloadOption) {
        val details = state.value.details ?: return
        downloads.enqueue(VideoDownloadRequest(details.id, details.title, details.channel, option.video, option.audio))
        _state.update { it.copy(notice = VideoNotice.DownloadStarted()) }
    }

    /** Volver a la búsqueda: el video se detiene. */
    fun close() {
        saveProgress()
        openJob?.cancel()
        skipper.clear()
        player.stop()
        player.clearMediaItems()
        attempts.clear()
        _state.update { VideoUiState(backgroundAudio = it.backgroundAudio) }
    }

    /** Hasta dónde se vio; también al salir de la pantalla y al cambiar de video. */
    fun saveProgress() {
        val details = state.value.details ?: return
        // Los en vivo quedan en el historial (para volver a abrirlos) pero sin posición.
        val position = if (details.durationMs > 0) player.currentPosition.takeIf { it > 0 } ?: return else 0L
        val video = VideoResult(details.id, details.title, details.channel, details.durationMs, details.thumbnailUrl)
        persistScope.launch { runCatching { history.save(video, position) } }
    }

    /** SponsorBlock en paralelo con el video: si llega después de que empezó, los saltos se ponen en ese momento. */
    private suspend fun loadSegments(id: String) {
        if (!settings.settings.first().skipSponsors) return
        val segments = skipSegments.forVideo(id)
        _state.update { it.copy(segments = segments) }
        skipper.set(segments)
    }

    /**
     * YouTube traduce el título y la descripción al idioma del teléfono. El idioma original es el de la pista de
     * audio original: si es otro, se piden en ese idioma (el video ya está sonando; el texto cambia al llegar).
     */
    private suspend fun loadOriginalText(details: VideoDetails) {
        val original = details.audioTracks.firstOrNull { it.kind == AudioKind.ORIGINAL }?.languageCode ?: return
        if (Locale.forLanguageTag(original).language == Locale.getDefault().language) return
        val text = source.text(details.id, original) ?: return
        _state.update { current ->
            val shown = current.details
            if (shown?.id != details.id) current else current.copy(details = shown.copy(title = text.title, description = text.description))
        }
    }

    private fun play(details: VideoDetails, stream: VideoStream?, positionMs: Long) {
        attempts.clear()
        attempts += sources.attempts(details, stream, state.value.audio ?: details.audio)
        if (!tryNext(positionMs)) _state.update { it.copy(failed = true) }
    }

    private fun tryNext(positionMs: Long): Boolean {
        val next = attempts.removeFirstOrNull() ?: return false
        player.setMediaSource(next(), positionMs)
        player.prepare()
        player.playWhenReady = true
        skipper.schedule()
        return true
    }

    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (
        // Sin conexión, video privado o YouTube cambió: la pantalla ofrece reintentar.
        @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
    ) {
        null
    }

    override fun onCleared() {
        saveProgress()
        player.removeListener(errors)
        skipper.clear()
        player.stop()
        player.clearMediaItems()
        holder.setVideoEnabled(true)
        VideoPlaybackService.stop(context)
    }

    private companion object {
        const val SAVE_EVERY_MS = 5_000L
    }
}
