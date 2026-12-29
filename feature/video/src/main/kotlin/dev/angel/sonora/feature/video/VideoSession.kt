package dev.angel.sonora.feature.video

import android.content.Context
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.backgroundScope
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.nullOnFault
import dev.angel.sonora.core.domain.model.AudioKind
import dev.angel.sonora.core.domain.model.DownloadedVideo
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
import dev.angel.sonora.core.domain.repository.VideoTopics
import dev.angel.sonora.core.domain.repository.VideosPausedException
import dev.angel.sonora.engine.video.DeviceDecoders
import dev.angel.sonora.engine.video.SponsorSkipper
import dev.angel.sonora.engine.video.VideoPlaybackService
import dev.angel.sonora.engine.video.VideoPlayerHolder
import dev.angel.sonora.engine.video.VideoQualities
import dev.angel.sonora.engine.video.VideoSources
import dev.angel.sonora.engine.video.autoHeight
import dev.angel.sonora.engine.video.download.DownloadOption
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
    /** Id del video abierto; null = ninguno. */
    val opened: String? = null,
    /** Es un video descargado: se reproduce del teléfono y no tiene detalles de YouTube. */
    val downloaded: DownloadedVideo? = null,
    val details: VideoDetails? = null,
    val loading: Boolean = false,
    val failed: Boolean = false,
    /** Falló porque YouTube puso en pausa los videos en este internet: se quita solo. */
    val paused: Boolean = false,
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
    /** "Solo audio": sin imagen (ni sus datos) hasta que se quite. */
    val audioOnly: Boolean = false,
) {
    /** Sigue sonando aunque deje de verse. */
    val keepsSounding: Boolean get() = backgroundAudio || audioOnly

    /** Hay algo que ver en chiquito al salir de la pantalla grande. */
    val canMinimize: Boolean get() = !failed && (details != null || downloaded != null)

    val title: String get() = details?.title ?: downloaded?.title.orEmpty()

    /** Si está abierto así, todavía cargando, sin detalles que enseñar. */
    fun fresh(id: String?, downloaded: DownloadedVideo? = null) =
        VideoUiState(opened = id, downloaded = downloaded, backgroundAudio = backgroundAudio, audioOnly = audioOnly)
}

/** Avisos sobre el video. [id] distingue dos avisos iguales seguidos (para volver a mostrarlo). */
sealed interface VideoNotice {
    val id: Long

    data class Skipped(val category: SkipCategory, override val id: Long = System.nanoTime()) : VideoNotice

    data class Resumed(val positionMs: Long, override val id: Long = System.nanoTime()) : VideoNotice

    data class DownloadStarted(override val id: Long = System.nanoTime()) : VideoNotice
}

/** Para que las pantallas de Surco lleguen al video abierto. */
@HiltViewModel
class VideoSessionViewModel @Inject constructor(val session: VideoSession) : ViewModel()

/**
 * El video abierto, uno para toda la app: la pantalla grande ([VideoActivity]) y el chiquito de Surco ([MiniVideo]) enseñan
 * el mismo, así que pasar de uno a otro no lo corta. Tampoco girar el teléfono, la ventana flotante o apagar la pantalla.
 * Guarda cada pocos segundos hasta dónde se vio ("Seguir viendo").
 */
@OptIn(UnstableApi::class)
@Singleton
class VideoSession @Inject constructor(
    @ApplicationContext private val context: Context,
    private val source: VideoSource,
    private val skipSegments: SkipSegments,
    private val settings: SettingsRepository,
    private val history: VideoHistory,
    private val topics: VideoTopics,
    private val downloads: VideoDownloads,
    private val holder: VideoPlayerHolder,
    /** "Transmitir" a un aparato de la red. */
    val caster: VideoCaster,
) {
    private val scope = backgroundScope(Dispatchers.Main.immediate, ErrorCode.VIDEO_LOAD)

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

    private val _onScreen = MutableStateFlow(false)

    /** Se ve en su pantalla grande (o en la ventana flotante del teléfono); si no, y hay uno abierto, sale en chiquito. */
    val onScreen: StateFlow<Boolean> = _onScreen.asStateFlow()

    /** El reproductor se crea con el primer video, no al abrir Surco. */
    private var started = false

    /** false desde que deja de verse hasta que se vuelve a ver: lo que termine de cargar mientras tanto no empieza solo. */
    private var seen = true

    /**
     * Se está viendo o está por empezar: al salir de Surco sigue en la ventana flotante. En pausa o con "Solo audio" no hay
     * nada que seguir viendo.
     */
    val isWatching: Boolean
        get() = with(state.value) { opened != null && !audioOnly && !failed && (loading || player.isUnderWay) }

    /** Lo que se guarda en el teléfono, fuera del hilo que dibuja. */
    private val persistScope = backgroundScope(Dispatchers.IO, ErrorCode.VIDEO_PROGRESS)

    private val errors = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            Faults.note(ErrorCode.VIDEO_LOAD, error, error.errorCodeName)
            // Al pasar la imagen de grande a chiquito con el teléfono muy ocupado, Media3 se rinde a los 2 s. El video está
            // bien: sigue donde iba.
            if (error.errorCode == PlaybackException.ERROR_CODE_TIMEOUT) return player.prepare()
            if (!tryNext(player.currentPosition)) _state.update { it.copy(failed = true) }
        }
    }

    private val skipper by lazy {
        SponsorSkipper(player) { segment -> _state.update { it.copy(notice = VideoNotice.Skipped(segment.category)) } }
    }

    private fun start() {
        if (started) return
        started = true
        player.addListener(errors)
        scope.launch {
            settings.settings.map { it.videoBackgroundAudio }.distinctUntilChanged().keepTrying().collect { enabled ->
                _state.update { it.copy(backgroundAudio = enabled) }
            }
        }
        scope.launch {
            while (isActive) {
                delay(SAVE_EVERY_MS)
                if (player.isPlaying) saveProgress()
            }
        }
    }

    /** La pantalla grande se ve: el video vuelve con su imagen. */
    fun shown() {
        _onScreen.value = true
        restoreImage()
    }

    /** Se ve otra vez (en grande o en chiquito) después de sonar sin imagen con la pantalla apagada. */
    fun restoreImage() {
        seen = true
        holder.setVideoEnabled(!state.value.audioOnly)
    }

    /** Deja la pantalla grande: queda en chiquito dentro de Surco y sigue igual. */
    fun minimize() {
        saveProgress()
        _onScreen.value = false
    }

    /** Dejó de verse (pantalla apagada, otra app): sigue solo el audio si así se eligió; si no, se pausa. */
    fun unseen() {
        saveProgress()
        seen = false
        if (state.value.keepsSounding && player.isPlaying) holder.setVideoEnabled(false) else player.pause()
    }

    fun setAudioOnly(enabled: Boolean) {
        _state.update { it.copy(audioOnly = enabled) }
        restoreImage()
    }

    /** Abre [id]; si es el que ya está, sigue donde va. */
    fun open(id: String) {
        val current = state.value
        if (current.opened == id && !current.failed) return
        load(id)
    }

    private fun load(id: String) {
        start()
        seen = true
        saveProgress()
        openJob?.cancel()
        player.stop()
        player.clearMediaItems()
        skipper.clear()
        _state.update { it.fresh(id).copy(loading = true) }
        openJob = scope.launch {
            launch { loadSegments(id) }
            var paused = false
            val details = attempt(onError = { paused = it is VideosPausedException }) { source.details(id) }
            if (details == null) {
                _state.update { it.copy(loading = false, failed = true, paused = paused) }
                return@launch
            }
            val options = withContext(Dispatchers.Default) { VideoQualities.options(details.streams, decoders::canPlay) }
            val chosen = preferredHeight?.let { VideoQualities.closest(options, it) } ?: VideoQualities.auto(options, autoHeight(context))
            // En vivo no hay "seguir donde lo dejaste": siempre se entra a lo que se transmite ahora.
            val resume = nullOnFault(ErrorCode.VIDEO_PROGRESS) { history.position(id) }
                ?.takeIf { details.durationMs > 0 && it < details.durationMs }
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
            // Sus parecidos ya vinieron con él: de ahí salen las recomendaciones, sin preguntar nada más.
            persistScope.launch { topics.opened(details.asResult(), details.related) }
            loadOriginalText(details)
        }
    }

    /** Un video del teléfono: sin red, sin historial ni detalles de YouTube. */
    fun openDownloaded(video: DownloadedVideo) {
        val current = state.value
        if (current.opened == video.uri && !current.failed) return
        start()
        seen = true
        saveProgress()
        openJob?.cancel()
        player.stop()
        player.clearMediaItems()
        skipper.clear()
        _state.update { it.fresh(video.uri, video) }
        val item = MediaItem.Builder()
            .setUri(video.uri)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(video.title).build())
            .build()
        attempts.clear()
        attempts += { DefaultMediaSourceFactory(context).createMediaSource(item) }
        tryNext(0)
    }

    fun retry() {
        state.value.downloaded?.let { return openDownloaded(it) }
        state.value.opened?.let(::load)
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
        scope.launch { settings.setVideoBackgroundAudio(enabled) }
    }

    fun download(option: DownloadOption) {
        val details = state.value.details ?: return
        downloads.enqueue(VideoDownloadRequest(details.id, details.title, details.channel, option.video, option.audio))
        _state.update { it.copy(notice = VideoNotice.DownloadStarted()) }
    }

    /** Se cierra: el video se detiene y se quita. */
    fun close() {
        if (state.value.opened == null) return
        saveProgress()
        openJob?.cancel()
        skipper.clear()
        player.stop()
        player.clearMediaItems()
        attempts.clear()
        _state.update { it.fresh(id = null).copy(audioOnly = false) }
        holder.setVideoEnabled(true)
        VideoPlaybackService.stop(context)
    }

    /** Hasta dónde se vio; también al salir de la pantalla y al cambiar de video. */
    fun saveProgress() {
        val details = state.value.details ?: return
        // Los en vivo quedan en el historial (para volver a abrirlos) pero sin posición.
        val position = if (details.durationMs > 0) player.currentPosition.takeIf { it > 0 } ?: return else 0L
        persistScope.launch { history.save(details.asResult(), position) }
    }

    private fun VideoDetails.asResult() = VideoResult(id, title, channel, durationMs, thumbnailUrl)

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
        player.playWhenReady = seen || state.value.keepsSounding
        skipper.schedule()
        return true
    }

    private suspend fun <T> attempt(onError: (Exception) -> Unit, block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (
        // Sin conexión, video privado o YouTube cambió: la pantalla ofrece reintentar.
        @Suppress("TooGenericExceptionCaught") e: Exception,
    ) {
        Faults.note(ErrorCode.VIDEO_LOAD, e)
        onError(e)
        null
    }

    private companion object {
        const val SAVE_EVERY_MS = 5_000L
    }
}
