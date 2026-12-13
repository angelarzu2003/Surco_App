package dev.angel.sonora.engine.recommender.ia

import dev.angel.sonora.core.domain.model.Mood
import dev.angel.sonora.core.domain.model.TrackFeatures
import dev.angel.sonora.core.domain.model.TrackId

/**
 * Lo que se hace con los datos de AcousticBrainz del mapa (mejora B, 10/12). Son probabilidades de sus clasificadores:
 * orientativas, siempre como señal suave y nunca como filtro duro. El análisis propio del teléfono, si existe, gana.
 */
internal object IaAudioFit {
    /** La tonalidad de catálogo es menos segura que la medida en el teléfono (ver ADR 0040). */
    const val CATALOG_KEY_CONFIDENCE = 0.5f

    /** Así se reconocen las características de catálogo: nunca se guardan en `track_features`. */
    const val CATALOG_VERSION = -1
    private const val PERCENT = 100f
    private const val MOOD_PARTS = 4 * PERCENT

    /**
     * Características "de catálogo" para ordenar transiciones (tempo, tonalidad, pulso) de una canción que el teléfono
     * no analizó. Solo para ordenar en memoria.
     */
    fun features(id: TrackId, audio: IaAudio): TrackFeatures = TrackFeatures(
        trackId = id,
        bpm = audio.bpm,
        beatStrength = audio.danceable / PERCENT,
        key = audio.key.coerceIn(0, KEYS - 1),
        major = audio.major,
        keyConfidence = CATALOG_KEY_CONFIDENCE,
        energy = (audio.party + audio.aggressive + audio.danceable) / (3 * PERCENT),
        loudnessLufs = null,
        brightness = audio.bright / PERCENT,
        spectralCutoffHz = 0f,
        suspectedLossy = false,
        suspectedUpsampled = false,
        embedding = FloatArray(0),
        version = CATALOG_VERSION,
        analyzedAtMs = 0L,
    )

    /**
     * 0–1: cuánto encaja con [mood] según sus ánimos.
     * - Energía y fiesta: fiesta, bailable y agresiva (o feliz) altas; relajada baja.
     * - Tranquila: relajada y acústica altas; agresiva y fiesta bajas.
     * - Concentración: relajada y acústica altas, poca voz y nada agresivo.
     */
    fun mood(mood: Mood, a: IaAudio): Float = when (mood) {
        Mood.ENERGY -> a.party + a.danceable + a.aggressive + (PERCENT - a.relaxed)
        Mood.PARTY -> a.party + a.danceable + a.happy + (PERCENT - a.relaxed)
        Mood.CHILL -> a.relaxed + a.acoustic + (PERCENT - a.aggressive) + (PERCENT - a.party)
        Mood.FOCUS -> a.relaxed + a.acoustic + (PERCENT - a.voice) + (PERCENT - a.aggressive)
    }.toFloat().div(MOOD_PARTS).coerceIn(0f, 1f)

    private const val KEYS = 12
}
