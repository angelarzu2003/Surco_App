package dev.angel.sonora.core.domain.playback

import dev.angel.sonora.core.domain.model.SentAudio
import kotlinx.coroutines.flow.StateFlow

/**
 * Cómo está sonando por dentro, para "Reportar un problema" (pedido del dueño, 20/12: el reporte SR-W2KGT2 de un
 * Xiaomi con interferencia no decía con qué se decodificaba ni cómo salía el audio, y no sirvió). Solo en memoria,
 * desde que se abrió la app; no se guarda ni se manda sin el reporte.
 */
interface PlaybackInsights {
    fun audio(): AudioInsights

    /** Cómo sale ahora la canción de la app, para "Calidad de audio"; null si todavía no suena nada. */
    val sent: StateFlow<SentAudio?>
}

/** Lo de ahora mismo, más las últimas canciones que sonaron (la primera es la actual). */
data class AudioInsights(
    /** El decodificador del teléfono ("c2.android.opus.decoder"); los de fabricante suelen traer la marca. */
    val decoder: String? = null,
    /** Lo que entra al decodificador: "audio/opus · 48000 Hz · 2 canales · 160 kbps". */
    val input: String? = null,
    /** Lo que sale al sistema: "PCM 16 bits · 48000 Hz · 2 canales". */
    val output: String? = null,
    /** El ecualizador o la normalización están sonando (efecto DynamicsProcessing encendido). */
    val effectsActive: Boolean = false,
    /** Ganancia de la normalización en la canción actual; null si está apagada. */
    val normalizationDb: Float? = null,
    /** Veces que el audio se quedó sin datos (cortes) desde que se abrió la app. */
    val underruns: Int = 0,
    /** Errores de la salida de audio o del decodificador desde que se abrió la app. */
    val audioErrors: Int = 0,
    val lastAudioError: String? = null,
    val recent: List<PlayedInsight> = emptyList(),
)

/** Una canción que sonó: de dónde vino, cómo se decodificó y salió, y qué falló mientras sonaba. */
data class PlayedInsight(
    val title: String,
    val artist: String,
    /** "youtube", "audius", "teléfono"… */
    val source: String,
    val decoder: String? = null,
    val input: String? = null,
    val output: String? = null,
    val normalizationDb: Float? = null,
    val underruns: Int = 0,
    val error: String? = null,
    val startedAtMs: Long,
)
