package dev.angel.sonora.core.domain.model

/** Cuánto exprimir el Bluetooth de los audífonos vinculados (Ajustes → Tus audífonos). */
enum class BluetoothQuality {
    /** El mejor códec a su máximo: LDAC siempre a 990 kbps. */
    MAX,

    /** El mejor códec, pero baja los kbps cuando la señal se pone mala, para que no se corte. */
    STEADY,

    /** Surco no pide nada: queda lo que elija Android. */
    SYSTEM,
}

/**
 * Un códec como lo describe Android. En los que se pueden elegir, cada bit de [sampleRates], [bits] y [channels] es un
 * valor posible; en el que se usa o se pide hay uno solo. [detail] es el ajuste propio del códec (en LDAC, los kbps).
 */
data class CodecSetup(val type: Int, val sampleRates: Int, val bits: Int, val channels: Int, val detail: Long = 0) {
    val kind: BluetoothCodecKind? get() = BluetoothCodecKind.fromAndroidType(type)

    /** En números, para mostrarlo; null si es un códec que Surco no conoce. */
    fun toCodec(): BluetoothCodec? = BluetoothCodecFlags.codec(type, sampleRates, bits, detail)
}

/** LDAC guarda su calidad en el primer ajuste propio del códec: fija, o adaptable a la señal (así viene de fábrica). */
object LdacQuality {
    const val BEST = 1000L
    const val ADAPTIVE = 1003L

    /** Los kbps fijos con 48 o 96 kHz y con 44.1 u 88.2 kHz. */
    private val FIXED_KBPS = mapOf(BEST to (990 to 909), 1001L to (660 to 606), 1002L to (330 to 303))
    private const val CD_FAMILY_HZ = 44_100

    /** null si se adapta a la señal. */
    fun kbps(detail: Long, sampleRateHz: Int?): Int? = FIXED_KBPS[detail]?.let { (standard, cd) ->
        if (sampleRateHz != null && sampleRateHz % CD_FAMILY_HZ == 0) cd else standard
    }
}

/** Qué hacer con el códec de unos audífonos vinculados. */
sealed interface CodecChoice {
    /** Los audífonos siguen negociando con el teléfono: Android todavía no haría caso. */
    data object Wait : CodecChoice

    /** Ya usan el mejor, no hay otro o el usuario prefiere que elija Android. */
    data object Keep : CodecChoice

    data class Ask(val setup: CodecSetup) : CodecChoice
}

/**
 * Qué códec pedirle a Android para unos audífonos vinculados: solo LDAC o aptX HD (los de alta resolución), a la
 * frecuencia más alta que admitan juntos el teléfono y los audífonos.
 */
object CodecRequests {
    private const val STEREO = 2
    private const val BITS_24 = 2

    fun choose(inUse: CodecSetup?, options: List<CodecSetup>, quality: BluetoothQuality): CodecChoice {
        if (quality == BluetoothQuality.SYSTEM) return CodecChoice.Keep
        // SBC lo llevan todos: mientras no está en la lista, Android no hace caso.
        if (inUse == null || options.none { it.kind == BluetoothCodecKind.SBC }) return CodecChoice.Wait
        val option = options.filter { it.kind?.hiRes == true }.maxByOrNull(::rank)
        // Un códec que Surco no conoce puede ser mejor que LDAC: no se toca.
        val current = inUse.kind
        if (option == null || current == null || rank(option) < current.rank) return CodecChoice.Keep
        val wanted = CodecSetup(
            type = option.type,
            sampleRates = option.sampleRates.takeHighestOneBit(),
            bits = bits(inUse, option),
            channels = if (option.channels and STEREO != 0) STEREO else option.channels.takeHighestOneBit(),
            detail = if (option.kind == BluetoothCodecKind.LDAC) ldacDetail(quality) else 0,
        )
        return if (matches(inUse, wanted)) CodecChoice.Keep else CodecChoice.Ask(wanted)
    }

    private fun rank(option: CodecSetup): Int = option.kind?.rank ?: 0

    /** 24 bits es todo lo que lleva LDAC; si ya va a 24 o 32 no se cambia por eso (cada cambio corta el sonido). */
    private fun bits(inUse: CodecSetup, option: CodecSetup): Int = when {
        inUse.type == option.type && inUse.bits >= BITS_24 -> inUse.bits
        option.bits and BITS_24 != 0 -> BITS_24
        else -> option.bits.takeHighestOneBit()
    }

    private fun ldacDetail(quality: BluetoothQuality) = if (quality == BluetoothQuality.MAX) LdacQuality.BEST else LdacQuality.ADAPTIVE

    private fun matches(inUse: CodecSetup, wanted: CodecSetup): Boolean =
        inUse.copy(detail = 0) == wanted.copy(detail = 0) && sameQuality(inUse, wanted)

    /** Solo LDAC tiene calidades; sin una fija puesta, Android la adapta. */
    private fun sameQuality(inUse: CodecSetup, wanted: CodecSetup): Boolean = when {
        wanted.kind != BluetoothCodecKind.LDAC -> true
        wanted.detail == LdacQuality.ADAPTIVE -> LdacQuality.kbps(inUse.detail, sampleRateHz = null) == null
        else -> inUse.detail == wanted.detail
    }
}
