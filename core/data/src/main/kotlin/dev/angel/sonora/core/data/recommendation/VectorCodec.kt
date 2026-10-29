package dev.angel.sonora.core.data.recommendation

/**
 * Vectores en float16 (2 bytes por valor, little-endian): 64 dimensiones = 128 bytes por canción. La precisión
 * (~3 cifras) sobra para similitudes; Java 20 trae `Float.floatToFloat16`, pero Android no.
 * Los números son los del formato IEEE 754 (sesgos de exponente, máscaras de bits): nombrarlos no aclara nada.
 */
@Suppress("MagicNumber")
internal object VectorCodec {
    fun encode(values: FloatArray): ByteArray {
        val bytes = ByteArray(values.size * 2)
        values.forEachIndexed { i, v ->
            val half = toHalf(v)
            bytes[2 * i] = (half and BYTE_MASK).toByte()
            bytes[2 * i + 1] = ((half shr BYTE_BITS) and BYTE_MASK).toByte()
        }
        return bytes
    }

    fun decode(bytes: ByteArray): FloatArray = FloatArray(bytes.size / 2) { i ->
        val half = (bytes[2 * i].toInt() and BYTE_MASK) or ((bytes[2 * i + 1].toInt() and BYTE_MASK) shl BYTE_BITS)
        toFloat(half)
    }

    /** IEEE 754 binario32 → binario16 con redondeo al más cercano; fuera de rango satura a ±infinito. */
    fun toHalf(value: Float): Int {
        val bits = value.toRawBits()
        val sign = (bits ushr 16) and SIGN_16
        val exponent = ((bits ushr 23) and 0xFF) - 127 + 15
        val mantissa = bits and 0x7FFFFF
        return when {
            value.isNaN() -> sign or 0x7E00

            exponent >= 0x1F -> sign or 0x7C00

            exponent <= 0 -> {
                if (exponent < -10) {
                    sign
                } else {
                    val m = (mantissa or 0x800000) shr (1 - exponent)
                    sign or ((m + 0x1000) shr 13)
                }
            }

            else -> sign or ((exponent shl 10) + ((mantissa + 0x1000) shr 13))
        }
    }

    fun toFloat(half: Int): Float {
        val sign = (half and SIGN_16) shl 16
        val exponent = (half ushr 10) and 0x1F
        val mantissa = half and 0x3FF
        val bits = when (exponent) {
            0 -> {
                if (mantissa == 0) {
                    sign
                } else {
                    // Subnormal: se normaliza desplazando la mantisa.
                    var e = -1
                    var m = mantissa
                    while (m and 0x400 == 0) {
                        m = m shl 1
                        e--
                    }
                    sign or ((e + 127 - 15 + 1) shl 23) or ((m and 0x3FF) shl 13)
                }
            }

            0x1F -> sign or 0x7F800000 or (mantissa shl 13)

            else -> sign or ((exponent - 15 + 127) shl 23) or (mantissa shl 13)
        }
        return Float.fromBits(bits)
    }

    private const val BYTE_MASK = 0xFF
    private const val BYTE_BITS = 8
    private const val SIGN_16 = 0x8000
}
