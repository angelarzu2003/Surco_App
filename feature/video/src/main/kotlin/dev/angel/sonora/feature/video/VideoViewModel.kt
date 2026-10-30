package dev.angel.sonora.feature.video

import android.content.Context
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.model.VideoDetails
import dev.angel.sonora.core.domain.model.VideoLinks
import dev.angel.sonora.core.domain.model.VideoResult
import dev.angel.sonora.core.domain.model.VideoStream
import dev.angel.sonora.core.domain.repository.VideoSource
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.angel.sonora.core.domain.model.SkipSegment
import dev.angel.sonora.core.domain.model.SkipCategory
import dev.angel.sonora.core.domain.repository.SkipSegments
import dev.angel.sonora.core.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.first
import dev.angel.sonora.core.domain.model.VideoAudio

data class VideoUiState(
    val query: String = "",
    val results: List<VideoResult> = emptyList(),
    val searching: Boolean = false,
    val searchFailed: Boolean = false,
    /** Ya terminó una búsqueda con este texto (para decir "sin resultados" en vez de la ayuda). */
    val searched: Boolean = false,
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
    /** La pista de sonido: la original, salvo que se elija un doblaje en la hoja de calidad. */
    val audio: VideoAudio? = null,
    /** Tramos de SponsorBlock de este video (se marcan en la barra de tiempo). */
    val segments: List<SkipSegment> = emptyList(),
    /** El último tramo saltado, para avisarlo unos segundos. */
    val skipped: SkipNotice? = null,
)

/** "Se saltó un patrocinio": [id] distingue dos saltos seguidos del mismo tipo. */
data class SkipNotice(val category: SkipCategory, val id: Long)

/**
 * Buscar y ver videos. El reproductor vive aquí (no en la pantalla) para que girar el teléfono o pasar a la ventana
 * flotante no corte el video. Pide el foco de audio: al empezar un video, la música de Sonora se pausa sola.
 */
@OptIn(UnstableApi::class)
@HiltViewModel
class VideoViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val source: VideoSource,
    private val skipSegments: SkipSegments,
    private val settings: SettingsRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(VideoUiState())
    val state: StateFlow<VideoUiState> = _state.asStateFlow()

    private val decoders = DeviceDecoders()
    private val http = DefaultHttpDataSource.Factory().setUserAgent(USER_AGENT).setAllowCrossProtocolRedirects(true)

    /** Imagen y sonido por trozos: así YouTube no frena la descarga (ver [ChunkedDataSource]). */
    private val chunked = ChunkedDataSource.Factory(http, CHUNK_BYTES)

    /** Si el video no arranca, se prueba lo siguiente: imagen y sonido aparte → 360p con sonido → HLS. */
    private val attempts = ArrayDeque<() -> MediaSource>()

    /** La altura que eligió el usuario; se mantiene para los siguientes videos. null = automática. */
    private var preferredHeight: Int? = null
    private var searchJob: Job? = null
    private var openJob: Job? = null

    val player: ExoPlayer = ExoPlayer.Builder(context)
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            true,
        )
        .setHandleAudioBecomingNoisy(true)
        // Arranca con 1 s de video listo (no 2.5 s): se ve antes; si se corta, espera un poco más para no cortarse otra vez.
        .setLoadControl(
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(MIN_BUFFER_MS, MAX_BUFFER_MS, START_BUFFER_MS, RESUME_BUFFER_MS)
                .build(),
        )
        .setSeekBackIncrementMs(SEEK_STEP_MS)
        .setSeekForwardIncrementMs(SEEK_STEP_MS)
        .build()
        .apply {
            addListener(
                object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        if (!tryNext(currentPosition)) _state.update { it.copy(failed = true) }
                    }
                },
            )
        }

    private val skipper = SponsorSkipper(player) { segment ->
        _state.update { it.copy(skipped = SkipNotice(segment.category, System.nanoTime())) }
    }

    fun setQuery(query: String) = _state.update { it.copy(query = query, searched = false) }

    /** Un enlace abre el video directamente; un nombre busca. */
    fun search() {
        val query = state.value.query.trim()
        if (query.isEmpty()) return
        VideoLinks.videoId(query)?.let {
            open(it)
            return
        }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _state.update { it.copy(searching = true, searchFailed = false) }
            val results = attempt { source.search(query) }
            _state.update { it.copy(searching = false, results = results.orEmpty(), searchFailed = results == null, searched = true) }
        }
    }

    fun open(id: String) {
        openJob?.cancel()
        player.stop()
        player.clearMediaItems()
        _state.update {
            it.copy(opened = id, details = null, loading = true, failed = false, qualities = emptyList(), quality = null, audio = null)
        }
        skipper.clear()
        _state.update { it.copy(segments = emptyList(), skipped = null) }
        openJob = viewModelScope.launch {
            launch { loadSegments(id) }
            val details = attempt { source.details(id) }
            if (details == null) {
                _state.update { it.copy(loading = false, failed = true) }
                return@launch
            }
            val options = withContext(Dispatchers.Default) { VideoQualities.options(details.streams, decoders::canPlay) }
            val chosen = preferredHeight?.let { VideoQualities.closest(options, it) } ?: VideoQualities.auto(options, autoHeight(context))
            _state.update {
                it.copy(
                    details = details,
                    loading = false,
                    qualities = options,
                    quality = chosen,
                    auto = preferredHeight == null,
                    audio = details.audio,
                )
            }
            play(details, chosen, positionMs = 0)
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

    fun dismissSkipNotice() = _state.update { it.copy(skipped = null) }

    /** SponsorBlock en paralelo con el video: si llega después de que empezó, los saltos se ponen en ese momento. */
    private suspend fun loadSegments(id: String) {
        if (!settings.settings.first().skipSponsors) return
        val segments = skipSegments.forVideo(id)
        _state.update { it.copy(segments = segments) }
        skipper.set(segments)
    }

    /** Volver a la búsqueda: el video se detiene. */
    fun close() {
        openJob?.cancel()
        skipper.clear()
        player.stop()
        player.clearMediaItems()
        attempts.clear()
        _state.update { it.copy(opened = null, details = null, loading = false, failed = false, qualities = emptyList(), quality = null) }
    }

    private fun play(details: VideoDetails, stream: VideoStream?, positionMs: Long) {
        attempts.clear()
        val audio = state.value.audio ?: details.audio
        if (stream != null && audio != null) {
            attempts += { MergingMediaSource(true, true, progressive(stream.url), progressive(audio.url)) }
        }
        details.muxed?.let { muxed -> attempts += { progressive(muxed.url) } }
        details.hlsUrl?.let { hls -> attempts += { HlsMediaSource.Factory(http).createMediaSource(MediaItem.fromUri(hls)) } }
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

    private fun progressive(url: String): MediaSource = ProgressiveMediaSource.Factory(chunked).createMediaSource(MediaItem.fromUri(url))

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
        player.release()
    }

    private companion object {
        const val USER_AGENT = "Sonora/0.1 (Android; ExoPlayer)"
        const val SEEK_STEP_MS = 10_000L

        /** 4 MB: YouTube entrega rápido hasta ~10 MB por pedido; más grande, lo frena. */
        const val CHUNK_BYTES = 4L * 1024 * 1024
        const val MIN_BUFFER_MS = 30_000
        const val MAX_BUFFER_MS = 60_000
        const val START_BUFFER_MS = 1_000
        const val RESUME_BUFFER_MS = 3_000
    }
}
