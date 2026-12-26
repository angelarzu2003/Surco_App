package dev.angel.sonora.core.domain.model

/** Cómo entrega la app la canción al sistema: lo dice el reproductor cuando abre la salida de audio. */
data class SentAudio(
    val sampleRateHz: Int,
    val bitsPerSample: Int? = null,
    /** Va comprimida al chip de audio, que la decodifica (ahorro de batería). */
    val compressed: Boolean = false,
    val equalizer: Boolean = false,
    /** "Mismo volumen en todas" le está subiendo o bajando el volumen a esta canción. */
    val volumeLeveled: Boolean = false,
)

/** Cómo sale la canción del teléfono hacia los audífonos. */
enum class PhoneStep {
    /** Bit a bit a un DAC USB: Android no la mezcla. */
    BIT_PERFECT,

    /** Comprimida al chip de audio, que la decodifica. */
    TO_THE_CHIP,

    /** La salida trabaja a otra frecuencia y Android la convierte. */
    CONVERTED,

    /** A su misma frecuencia. */
    AS_IS,
}

/** El consejo sobre los audífonos: uno solo, el que más ayuda ahora mismo. */
enum class HeadphonesAdvice {
    /** Falta el permiso para leer el Bluetooth. */
    ALLOW,

    /** Android pregunta una vez y desde entonces Surco les pide su mejor códec. */
    LINK,

    /** Vinculados, pero usan un códec peor del que pueden. */
    USE_BEST,

    /** Van por LE Audio, que no tiene LDAC. */
    LEAVE_LE_AUDIO,

    /** Tienen LDAC, pero no lo ofrecen: está apagado en la app de su marca. */
    TURN_ON_LDAC,

    /** Usan lo mejor que pueden. */
    ALL_GOOD,
    ;

    companion object {
        /** null si no hay audífonos Bluetooth o nada útil que decir. [lossless]: con las demás canciones cualquier códec basta. */
        fun of(route: AudioRoute, lossless: Boolean): HeadphonesAdvice? {
            if (route.output != AudioOutput.BLUETOOTH) return null
            val headphones = route.headphones
            val onHiRes = headphones?.inUse?.kind?.hiRes == true && !headphones.belowBest
            val ldacOff = lossless && headphones?.shouldHaveLdac == true
            return when {
                route.codecsNeedPermission -> ALLOW
                route.leAudio -> LEAVE_LE_AUDIO.takeIf { ldacOff }
                route.link == HeadphonesLink.AVAILABLE && !onHiRes -> LINK
                headphones?.belowBest == true -> USE_BEST
                ldacOff -> TURN_ON_LDAC
                headphones?.inUse != null -> ALL_GOOD
                else -> null
            }
        }
    }
}

/** El camino de lo que suena hasta los oídos: la canción, lo que le hace el teléfono y por dónde sale. */
data class AudioPath(
    /** null si todavía no suena nada. */
    val step: PhoneStep?,
    val sampleRateHz: Int?,
    /** Solo en las canciones sin pérdida: en las comprimidas los bits no dicen nada de cómo suenan. */
    val bitsPerSample: Int?,
    /** La canción es la que limita: ni los mejores audífonos la harían sonar mejor. */
    val songLimits: Boolean,
    val advice: HeadphonesAdvice?,
) {
    companion object {
        fun of(track: Track, sent: SentAudio?, route: AudioRoute): AudioPath {
            val step = sent?.let { stepOf(it, route) }
            return AudioPath(
                step = step,
                sampleRateHz = if (step == PhoneStep.CONVERTED) route.mixerRateHz else sent?.sampleRateHz,
                // Una canción de 16 bits viaja en un formato de 24: no por eso gana detalle.
                bitsPerSample = sent?.bitsPerSample?.takeIf { track.codec.isLossless }?.let { minOf(it, track.bitDepth ?: it) },
                songLimits = track.quality == QualityLevel.STANDARD || track.quality == QualityLevel.LOW,
                advice = HeadphonesAdvice.of(route, lossless = track.codec.isLossless),
            )
        }

        private fun stepOf(sent: SentAudio, route: AudioRoute): PhoneStep = when {
            route.bitPerfect -> PhoneStep.BIT_PERFECT
            sent.compressed -> PhoneStep.TO_THE_CHIP
            route.mixerRateHz != null && route.mixerRateHz != sent.sampleRateHz -> PhoneStep.CONVERTED
            else -> PhoneStep.AS_IS
        }
    }
}
