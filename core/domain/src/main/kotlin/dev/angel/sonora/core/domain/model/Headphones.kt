package dev.angel.sonora.core.domain.model

/**
 * Códecs Bluetooth (A2DP y LE Audio), de peor a mejor según [rank]. [maxKbps] es lo más que puede mandar cada uno según
 * su estándar (null si depende demasiado del teléfono): con mala señal Android puede mandar menos.
 */
enum class BluetoothCodecKind(val displayName: String, val maxKbps: Int?, val rank: Int, val hiRes: Boolean) {
    SBC("SBC", maxKbps = 328, rank = 0, hiRes = false),
    AAC("AAC", maxKbps = 320, rank = 1, hiRes = false),
    APTX("aptX", maxKbps = 384, rank = 2, hiRes = false),
    LC3("LC3 (LE Audio)", maxKbps = null, rank = 3, hiRes = false),
    OPUS("Opus", maxKbps = null, rank = 3, hiRes = false),
    APTX_HD("aptX HD", maxKbps = 576, rank = 4, hiRes = true),
    LDAC("LDAC", maxKbps = 990, rank = 5, hiRes = true),
    ;

    companion object {
        /** Desde `BluetoothCodecConfig.SOURCE_CODEC_TYPE_*`; null si es uno que Surco no conoce. */
        @Suppress("MagicNumber")
        fun fromAndroidType(type: Int): BluetoothCodecKind? = when (type) {
            0 -> SBC
            1 -> AAC
            2 -> APTX
            3 -> APTX_HD
            4 -> LDAC
            5 -> LC3
            6 -> OPUS
            else -> null
        }
    }
}

/** Un códec con la mejor frecuencia y bits que se negoció (el que se usa) o que se puede negociar (lo que soportan). */
data class BluetoothCodec(
    val kind: BluetoothCodecKind,
    val sampleRateHz: Int? = null,
    val bitsPerSample: Int? = null,
    /** Los kbps que manda siempre (LDAC con calidad fija); null si se adapta a la señal o no se sabe. */
    val fixedKbps: Int? = null,
) {
    companion object {
        /** El que suena mejor: códec, luego bits y frecuencia. */
        val BETTER: Comparator<BluetoothCodec> = compareBy<BluetoothCodec> { it.kind.rank }
            .thenBy { it.bitsPerSample ?: 0 }
            .thenBy { it.sampleRateHz ?: 0 }
    }
}

/**
 * Unos audífonos Bluetooth que Surco vio conectados. [id] es una huella de su dirección (la dirección no se guarda).
 * [inUse]: el códec que Android avisó que usaba la última vez; [capabilities]: los que pueden usar con este teléfono.
 */
data class Headphones(
    val id: String,
    val name: String?,
    val inUse: BluetoothCodec?,
    val capabilities: List<BluetoothCodec>,
    val seenAtMs: Long,
    val connected: Boolean = false,
) {
    /** Lo mejor que pueden sonar con este teléfono (null si todavía no se sabe). */
    val best: BluetoothCodec? get() = (capabilities + listOfNotNull(inUse)).maxWithOrNull(BluetoothCodec.BETTER)

    /** Usan un códec peor del que pueden (p. ej. AAC con audífonos que soportan LDAC). */
    val belowBest: Boolean get() {
        val current = inUse ?: return false
        val top = best ?: return false
        return current.kind.rank < top.kind.rank
    }

    /** Ya se sabe algo de su calidad (Android avisó al menos una vez). */
    val known: Boolean get() = inUse != null || capabilities.isNotEmpty()

    /**
     * Son unos Sony que traen LDAC y no lo están ofreciendo: en Sound Connect viene elegida la conexión estable, que lo
     * apaga, y ninguna app puede encenderlo desde el teléfono.
     */
    val shouldHaveLdac: Boolean
        get() = known && best?.kind != BluetoothCodecKind.LDAC && name?.let(SONY_WITH_LDAC::containsMatchIn) == true

    private companion object {
        val SONY_WITH_LDAC = Regex(
            "WH-1000XM[2-9]|WF-1000XM[4-9]|WI-1000XM2|WH-CH720N|WH-ULT900N|ULT WEAR|LinkBuds (S|Fit)\\b",
            RegexOption.IGNORE_CASE,
        )
    }
}

/** Lee los indicadores de `BluetoothCodecConfig` (cada bit es una frecuencia o una profundidad). */
@Suppress("MagicNumber")
object BluetoothCodecFlags {
    private val SAMPLE_RATES = listOf(1 to 44_100, 2 to 48_000, 4 to 88_200, 8 to 96_000, 16 to 176_400, 32 to 192_000)
    private val BITS = listOf(1 to 16, 2 to 24, 4 to 32)

    /** La frecuencia más alta del indicador (uno solo en el códec en uso; varios juntos en lo que soportan). */
    fun maxSampleRate(mask: Int): Int? = SAMPLE_RATES.filter { (flag, _) -> mask and flag != 0 }.maxOfOrNull { it.second }

    fun maxBitsPerSample(mask: Int): Int? = BITS.filter { (flag, _) -> mask and flag != 0 }.maxOfOrNull { it.second }

    /** Un `BluetoothCodecConfig` en números: null si el códec no se conoce. [detail]: su ajuste propio (kbps en LDAC). */
    fun codec(type: Int, sampleRateMask: Int, bitsMask: Int, detail: Long = 0): BluetoothCodec? {
        val kind = BluetoothCodecKind.fromAndroidType(type) ?: return null
        val rate = maxSampleRate(sampleRateMask)
        val kbps = if (kind == BluetoothCodecKind.LDAC) LdacQuality.kbps(detail, rate) else null
        return BluetoothCodec(kind, rate, maxBitsPerSample(bitsMask), kbps)
    }

    /** Los que soportan, uno por códec (el de mejores bits y frecuencia) y el mejor primero. */
    fun capabilities(codecs: List<BluetoothCodec>): List<BluetoothCodec> =
        codecs.groupBy { it.kind }.values.mapNotNull { same -> same.maxWithOrNull(BluetoothCodec.BETTER) }
            .sortedWith(BluetoothCodec.BETTER.reversed())
}
