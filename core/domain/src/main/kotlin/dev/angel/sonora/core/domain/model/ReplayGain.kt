package dev.angel.sonora.core.domain.model

/**
 * Lee la ganancia de normalización de las etiquetas del archivo (plan: "Normalización de volumen").
 * - `REPLAYGAIN_TRACK_GAIN` = "-7.53 dB" (FLAC/Vorbis, ID3 TXXX en MP3).
 * - `R128_TRACK_GAIN` (Opus): entero Q7.8 relativo a −23 LUFS; se lleva a la referencia de ReplayGain (+5 dB).
 */
object ReplayGain {
    private const val TRACK_GAIN = "REPLAYGAIN_TRACK_GAIN"
    private const val R128_TRACK_GAIN = "R128_TRACK_GAIN"
    private const val Q78_SCALE = 256f
    private const val R128_TO_REPLAYGAIN_DB = 5f
    private val NUMBER = Regex("[-+]?\\d+(?:[.,]\\d+)?")

    /** Ganancia en dB para una etiqueta, o null si no es de normalización o no se entiende. */
    fun parse(key: String, value: String): Float? = when (key.trim().uppercase()) {
        TRACK_GAIN -> NUMBER.find(value)?.value?.replace(',', '.')?.toFloatOrNull()
        R128_TRACK_GAIN -> value.trim().toIntOrNull()?.let { it / Q78_SCALE + R128_TO_REPLAYGAIN_DB }
        else -> null
    }

    /** La ganancia que se aplica: acotada para que una etiqueta rara no deje la canción muda o saturada. */
    fun clamp(db: Float): Float = db.coerceIn(MIN_DB, MAX_DB)

    /** Ganancia de una etiqueta (referencia −18 LUFS de ReplayGain 2) llevada a la meta de [TARGET_LUFS]. */
    fun fromTag(db: Float): Float = clamp(db + TARGET_LUFS - REPLAYGAIN_REFERENCE_LUFS)

    /** Sin etiquetas: la sonoridad que midió el motor de audio (BS.1770) hasta la meta. */
    fun fromLoudness(lufs: Float): Float = clamp(TARGET_LUFS - lufs)

    /** Meta del plan ("LUFS a −14"), la de las plataformas de streaming. */
    const val TARGET_LUFS = -14f
    private const val REPLAYGAIN_REFERENCE_LUFS = -18f

    const val MIN_DB = -15f
    const val MAX_DB = 6f
}
