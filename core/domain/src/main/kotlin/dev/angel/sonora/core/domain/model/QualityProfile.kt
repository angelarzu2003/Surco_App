package dev.angel.sonora.core.domain.model

/** Perfiles de "Ajustes → Calidad de audio" (tabla del plan). */
enum class QualityProfile {
    /** Lo mejor que haya: FLAC/ALAC 24-bit sin remuestreo si existe. */
    MAX,

    /** Sin pérdida 16-bit / 44.1 kHz cuando haya; si solo hay Hi-Res, esa con Wi-Fi; si no, lo mejor con pérdida. */
    HIGH,

    /** Con pérdida hasta ~256 kbps (AAC 256 / Opus 160). */
    BALANCED,

    /** ~96–128 kbps para datos móviles. */
    SAVER,

    /** Alta con Wi-Fi, Equilibrada con datos móviles. */
    AUTO,
}

/** Elige, entre las opciones de una canción, la que corresponde al perfil (ver tabla de perfiles del plan). */
object CandidateSelector {
    private const val BALANCED_MAX_KBPS = 256
    private const val SAVER_MAX_KBPS = 128

    fun effective(profile: QualityProfile, metered: Boolean): QualityProfile = when (profile) {
        QualityProfile.AUTO -> if (metered) QualityProfile.BALANCED else QualityProfile.HIGH
        else -> profile
    }

    /** [candidates] en cualquier orden; devuelve null solo si la lista está vacía. */
    fun pick(candidates: List<StreamCandidate>, profile: QualityProfile, metered: Boolean): StreamCandidate? {
        if (candidates.isEmpty()) return null
        val best = candidates.sortedWith(BEST_FIRST)
        return when (effective(profile, metered)) {
            QualityProfile.MAX, QualityProfile.AUTO -> best.first()

            // Sin pérdida de calidad CD antes que Hi-Res (pesa 3 veces más y casi nadie lo distingue por Bluetooth).
            QualityProfile.HIGH -> best.firstOrNull { it.quality == QualityLevel.LOSSLESS }
                ?: best.first().takeIf { it.codec.isLossless && !metered }
                ?: best.firstOrNull { !it.codec.isLossless }
                ?: best.first()

            QualityProfile.BALANCED -> lossyUpTo(best, BALANCED_MAX_KBPS)

            QualityProfile.SAVER -> lossyUpTo(best, SAVER_MAX_KBPS)
        }
    }

    /** La mejor con pérdida que no pase de [maxKbps]; si todas pasan, la más liviana. */
    private fun lossyUpTo(best: List<StreamCandidate>, maxKbps: Int): StreamCandidate {
        val lossy = best.filter { !it.codec.isLossless }
        return lossy.firstOrNull { (it.bitrateKbps ?: 0) in 1..maxKbps }
            ?: lossy.minByOrNull { it.bitrateKbps ?: Int.MAX_VALUE }
            ?: best.last()
    }

    /** Mejor primero: nivel de calidad, luego bits, frecuencia y bitrate. */
    val BEST_FIRST: Comparator<StreamCandidate> = compareBy<StreamCandidate> { it.quality.ordinal } // HI_RES primero, UNKNOWN último
        .thenByDescending { it.bitDepth ?: 0 }
        .thenByDescending { it.sampleRateHz ?: 0 }
        .thenByDescending { it.bitrateKbps ?: 0 }
}
