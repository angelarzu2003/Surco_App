package dev.angel.sonora.engine.playback.effects

import android.media.audiofx.DynamicsProcessing
import android.os.Build
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.media3.common.C
import androidx.media3.common.Metadata
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.AudioEffectsSettings
import dev.angel.sonora.core.domain.model.EqBands
import dev.angel.sonora.core.domain.model.ReplayGain
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.engine.playback.MediaIds
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Ecualizador de 10 bandas, limitador y normalización con `DynamicsProcessing` (Android 9+), aplicado a la sesión
 * de audio del reproductor. Trabaja en coma flotante sobre la salida, así que no baja la resolución del archivo
 * (los procesadores de Media3 obligarían a pasar todo a 16-bit; ver ADR 0008). Con bit-perfect se apaga.
 */
@OptIn(UnstableApi::class)
internal class AudioEffectsController(
    private val player: Player,
    /** Sonoridad medida por el motor de audio para canciones sin etiqueta ReplayGain. */
    private val loudnessOf: suspend (TrackId) -> Float?,
    private val scope: CoroutineScope,
    /** Cada vez que cambia: si el efecto suena, la normalización de la canción (null si está apagada) y si va el ecualizador. */
    private val onState: (active: Boolean, normalizationDb: Float?, equalizer: Boolean) -> Unit = { _, _, _ -> },
) : Player.Listener {

    private var settings = AudioEffectsSettings()
    private var normalizationDb: Float? = null
    private var loudnessJob: Job? = null
    private var bitPerfect = false
    private var effect: Any? = null // DynamicsProcessing (API 28+); Any para no cargar la clase en Android 8.

    fun start(sessionId: Int) {
        player.addListener(this)
        attach(sessionId)
    }

    fun release() {
        loudnessJob?.cancel()
        player.removeListener(this)
        releaseEffect()
    }

    fun update(settings: AudioEffectsSettings) {
        this.settings = settings
        apply()
    }

    fun setBitPerfect(active: Boolean) {
        bitPerfect = active
        apply()
    }

    override fun onAudioSessionIdChanged(audioSessionId: Int) = attach(audioSessionId)

    /** Etiqueta ReplayGain si la hay; si no, la sonoridad analizada (llega un momento después, de Room). */
    override fun onTracksChanged(tracks: Tracks) {
        loudnessJob?.cancel()
        val tag = readReplayGain(tracks)
        normalizationDb = tag?.let(ReplayGain::fromTag)
        apply()
        if (tag != null) return
        val trackId = player.currentMediaItem?.mediaId?.let(MediaIds::trackId) ?: return
        loudnessJob = scope.launch {
            val lufs = loudnessOf(trackId) ?: return@launch
            normalizationDb = ReplayGain.fromLoudness(lufs)
            apply()
        }
    }

    private fun attach(sessionId: Int) {
        releaseEffect()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || sessionId == C.AUDIO_SESSION_ID_UNSET) return
        effect = runCatching { createEffect(sessionId) }.onFailure { Faults.note(ErrorCode.PLAY_EFFECTS, it) }.getOrNull()
        apply()
    }

    private fun apply() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val dp = effect as? DynamicsProcessing
        val eq = settings.equalizerEnabled && !bitPerfect
        val normalizing = settings.normalizeVolume && !bitPerfect
        val normalization = if (normalizing) normalizationDb ?: 0f else 0f
        val inputGain = normalization + if (eq) settings.preampDb else 0f
        val needed = eq || inputGain != 0f
        onState(needed && dp != null, normalization.takeIf { normalizing }, eq)
        if (dp == null) return
        runCatching {
            if (needed) {
                EqBands.CENTERS_HZ.indices.forEach { band ->
                    val gain = if (eq) settings.gainsDb.getOrElse(band) { 0f } else 0f
                    dp.setPreEqBandAllChannelsTo(band, DynamicsProcessing.EqBand(true, CUTOFFS_HZ[band], gain))
                }
                dp.setInputGainAllChannelsTo(inputGain)
            }
            dp.enabled = needed
        }.onFailure { Faults.note(ErrorCode.PLAY_EFFECTS, it) }
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun createEffect(sessionId: Int): DynamicsProcessing {
        val preEq = DynamicsProcessing.Eq(true, true, EqBands.COUNT).apply {
            CUTOFFS_HZ.forEachIndexed { band, cutoff -> setBand(band, DynamicsProcessing.EqBand(true, cutoff, 0f)) }
        }
        // El limitador evita que subir bandas o la normalización saturen (recorte digital).
        val limiter = DynamicsProcessing.Limiter(
            true,
            true,
            0,
            LIMITER_ATTACK_MS,
            LIMITER_RELEASE_MS,
            LIMITER_RATIO,
            LIMITER_THRESHOLD_DB,
            0f,
        )
        val config = DynamicsProcessing.Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
            CHANNELS,
            true,
            EqBands.COUNT,
            false,
            0,
            false,
            0,
            true,
        ).setPreEqAllChannelsTo(preEq).setLimiterAllChannelsTo(limiter).build()
        return DynamicsProcessing(0, sessionId, config)
    }

    private fun releaseEffect() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) (effect as? DynamicsProcessing)?.release()
        effect = null
    }

    /** ReplayGain de la pista de audio seleccionada (comentarios Vorbis/FLAC u ID3 TXXX). */
    private fun readReplayGain(tracks: Tracks): Float? = tracks.groups
        .filter { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
        .flatMap { group -> (0 until group.length).map { group.getTrackFormat(it) } }
        .mapNotNull { it.metadata }
        .firstNotNullOfOrNull(::replayGainOf)

    private fun replayGainOf(metadata: Metadata): Float? = (0 until metadata.length()).firstNotNullOfOrNull { index ->
        when (val entry = metadata.get(index)) {
            is VorbisComment -> ReplayGain.parse(entry.key, entry.value)
            is TextInformationFrame -> entry.description?.let { key -> entry.values.firstOrNull()?.let { ReplayGain.parse(key, it) } }
            else -> null
        }
    }

    private companion object {
        const val CHANNELS = 2
        const val LIMITER_ATTACK_MS = 1f
        const val LIMITER_RELEASE_MS = 60f
        const val LIMITER_RATIO = 10f
        const val LIMITER_THRESHOLD_DB = -1f

        /** Límite superior de cada banda: punto medio (geométrico) entre centros vecinos; la última llega a 20 kHz. */
        val CUTOFFS_HZ: List<Float> = EqBands.CENTERS_HZ.mapIndexed { index, center ->
            EqBands.CENTERS_HZ.getOrNull(index + 1)?.let { next -> sqrt(center.toFloat() * next) } ?: MAX_HZ
        }

        const val MAX_HZ = 20_000f
    }
}
