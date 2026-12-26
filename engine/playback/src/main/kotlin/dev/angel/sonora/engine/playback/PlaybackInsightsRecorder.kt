package dev.angel.sonora.engine.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.SentAudio
import dev.angel.sonora.core.domain.playback.AudioInsights
import dev.angel.sonora.core.domain.playback.PlaybackInsights
import dev.angel.sonora.core.domain.playback.PlayedInsight
import dev.angel.sonora.core.domain.repository.Diagnostics
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Anota cómo suena cada canción por dentro: qué decodificador del teléfono la abrió, qué formato le entró y cuál salió
 * al sistema, la normalización, los cortes (búfer vacío) y los errores de audio. Lo usa "Reportar un problema"
 * ([audio]); al registro de diagnóstico van solo los cambios (nunca títulos, como pide [Diagnostics]).
 */
@Singleton
@OptIn(UnstableApi::class)
class PlaybackInsightsRecorder @Inject constructor(private val diagnostics: Diagnostics) :
    PlaybackInsights,
    AnalyticsListener {

    private val lock = Any()
    private var now = AudioInsights()
    private var song: PlayedInsight? = null
    private val past = ArrayDeque<PlayedInsight>()
    private var songErrors = 0
    private var loggedDecoder: String? = null
    private var loggedOutput: String? = null
    private var loggedEffects: String? = null
    private var equalizer = false
    private var volumeLeveled = false
    private val _sent = MutableStateFlow<SentAudio?>(null)
    override val sent: StateFlow<SentAudio?> = _sent.asStateFlow()

    override fun audio(): AudioInsights = synchronized(lock) { now.copy(recent = listOfNotNull(song) + past) }

    /** Lo pone el controlador de efectos cada vez que cambia: si suena el efecto y cuánto sube o baja la canción. */
    fun effects(active: Boolean, normalizationDb: Float?, equalizer: Boolean = false) {
        this.equalizer = active && equalizer
        volumeLeveled = active && normalizationDb != null && normalizationDb != 0f
        _sent.update { it?.copy(equalizer = this.equalizer, volumeLeveled = volumeLeveled) }
        val text = "efectos ${if (active) "encendidos" else "apagados"}, normalización ${normalizationDb?.let(::db) ?: "apagada"}"
        val changed = synchronized(lock) {
            now = now.copy(effectsActive = active, normalizationDb = normalizationDb)
            song = song?.copy(normalizationDb = normalizationDb)
            (text != loggedEffects).also { loggedEffects = text }
        }
        if (changed) diagnostics.event(AREA, text)
    }

    override fun onMediaItemTransition(eventTime: AnalyticsListener.EventTime, mediaItem: MediaItem?, reason: Int) = synchronized(lock) {
        song?.let { past.addFirst(it) }
        while (past.size >= MAX_RECENT) past.removeLast()
        songErrors = 0
        song = mediaItem?.let { item ->
            PlayedInsight(
                title = item.mediaMetadata.title?.toString().orEmpty(),
                artist = item.mediaMetadata.artist?.toString().orEmpty(),
                source = source(item),
                normalizationDb = now.normalizationDb,
                startedAtMs = System.currentTimeMillis(),
            )
        }
    }

    override fun onAudioDecoderInitialized(
        eventTime: AnalyticsListener.EventTime,
        decoderName: String,
        initializedTimestampMs: Long,
        initializationDurationMs: Long,
    ) {
        val input = synchronized(lock) {
            now = now.copy(decoder = decoderName)
            song = song?.copy(decoder = decoderName)
            now.input
        }
        logDecoder("$decoderName${input?.let { " para $it" }.orEmpty()}")
    }

    override fun onAudioInputFormatChanged(
        eventTime: AnalyticsListener.EventTime,
        format: Format,
        decoderReuseEvaluation: DecoderReuseEvaluation?,
    ) {
        val input = describe(format)
        synchronized(lock) {
            now = now.copy(input = input)
            song = song?.copy(input = input)
        }
    }

    override fun onAudioTrackInitialized(eventTime: AnalyticsListener.EventTime, audioTrackConfig: AudioSink.AudioTrackConfig) {
        _sent.value = SentAudio(
            sampleRateHz = audioTrackConfig.sampleRate,
            bitsPerSample = bits(audioTrackConfig.encoding),
            compressed = audioTrackConfig.offload,
            equalizer = equalizer,
            volumeLeveled = volumeLeveled,
        )
        val output = describe(audioTrackConfig)
        val changed = synchronized(lock) {
            now = now.copy(output = output)
            song = song?.copy(output = output)
            (output != loggedOutput).also { loggedOutput = output }
        }
        if (changed) diagnostics.event(AREA, "salida $output")
    }

    /** Un corte: el sistema pidió audio y no había. Al registro, el primero de cada canción y luego cada [UNDERRUN_LOG_EVERY]. */
    override fun onAudioUnderrun(
        eventTime: AnalyticsListener.EventTime,
        bufferSize: Int,
        bufferSizeMs: Long,
        elapsedSinceLastFeedMs: Long,
    ) {
        val count = synchronized(lock) {
            now = now.copy(underruns = now.underruns + 1)
            song = song?.copy(underruns = (song?.underruns ?: 0) + 1)
            song?.underruns ?: 0
        }
        if (count == 1 || count % UNDERRUN_LOG_EVERY == 0) {
            diagnostics.event(
                AREA,
                "corte de audio n.º $count en esta canción (búfer de $bufferSizeMs ms, sin datos hace $elapsedSinceLastFeedMs ms)",
            )
        }
    }

    override fun onAudioSinkError(eventTime: AnalyticsListener.EventTime, audioSinkError: Exception) = audioError("salida", audioSinkError)

    override fun onAudioCodecError(eventTime: AnalyticsListener.EventTime, audioCodecError: Exception) =
        audioError("decodificador", audioCodecError)

    override fun onPlayerError(eventTime: AnalyticsListener.EventTime, error: PlaybackException) = synchronized(lock) {
        song = song?.copy(error = error.errorCodeName)
    }

    private fun audioError(where: String, error: Exception) {
        val text = "error de $where: ${error.javaClass.simpleName}: ${error.message.orEmpty().take(MAX_MESSAGE)}"
        val log = synchronized(lock) {
            now = now.copy(audioErrors = now.audioErrors + 1, lastAudioError = text)
            song = song?.copy(error = text)
            ++songErrors <= MAX_ERRORS_LOGGED
        }
        if (log) diagnostics.event(AREA, text)
    }

    private fun logDecoder(text: String) {
        val changed = synchronized(lock) { (text != loggedDecoder).also { loggedDecoder = text } }
        if (changed) diagnostics.event(AREA, "decodificador $text")
    }

    internal companion object {
        private const val AREA = "audio"
        private const val MAX_RECENT = 10
        private const val UNDERRUN_LOG_EVERY = 10
        private const val MAX_ERRORS_LOGGED = 3
        private const val MAX_MESSAGE = 160
        private const val KBPS = 1000

        /** "youtube", "audius", "teléfono"…: de dónde viene. */
        fun source(item: MediaItem): String {
            val uri = (item.localConfiguration?.uri ?: item.requestMetadata.mediaUri)?.toString() ?: return "sin dirección"
            return RemoteTrack.parseUri(uri)?.first?.key ?: "teléfono"
        }

        fun describe(format: Format): String = listOfNotNull(
            format.sampleMimeType ?: format.containerMimeType,
            format.sampleRate.takeIf { it != Format.NO_VALUE }?.let { "$it Hz" },
            format.channelCount.takeIf { it != Format.NO_VALUE }?.let { "$it canales" },
            format.bitrate.takeIf { it != Format.NO_VALUE }?.let { "${it / KBPS} kbps" },
            format.codecs,
        ).joinToString(" · ")

        fun describe(config: AudioSink.AudioTrackConfig): String = listOfNotNull(
            encoding(config.encoding),
            "${config.sampleRate} Hz",
            "${Integer.bitCount(config.channelConfig)} canales",
            "offload".takeIf { config.offload },
            "túnel".takeIf { config.tunneling },
            "búfer ${config.bufferSize} B",
        ).joinToString(" · ")

        fun encoding(value: Int): String = when (value) {
            C.ENCODING_PCM_16BIT -> "PCM 16 bits"
            C.ENCODING_PCM_24BIT -> "PCM 24 bits"
            C.ENCODING_PCM_32BIT -> "PCM 32 bits"
            C.ENCODING_PCM_FLOAT -> "PCM coma flotante"
            C.ENCODING_PCM_8BIT -> "PCM 8 bits"
            C.ENCODING_OPUS -> "Opus comprimido"
            C.ENCODING_AAC_LC -> "AAC comprimido"
            C.ENCODING_MP3 -> "MP3 comprimido"
            else -> "codificación $value"
        }

        /** Los bits de cada muestra que llegan enteros; null si va comprimida. La coma flotante de 32 lleva exactos 24. */
        @Suppress("MagicNumber")
        fun bits(encoding: Int): Int? = when (encoding) {
            C.ENCODING_PCM_8BIT -> 8
            C.ENCODING_PCM_16BIT -> 16
            C.ENCODING_PCM_24BIT, C.ENCODING_PCM_FLOAT -> 24
            C.ENCODING_PCM_32BIT -> 32
            else -> null
        }

        fun db(value: Float): String = String.format(Locale.ROOT, "%+.1f dB", value)
    }
}
