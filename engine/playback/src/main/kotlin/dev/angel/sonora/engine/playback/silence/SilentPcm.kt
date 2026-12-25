package dev.angel.sonora.engine.playback.silence

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/** Si un trozo de audio es silencio: ninguna muestra pasa de −60 dB. Con música sale en las primeras muestras. */
@OptIn(UnstableApi::class)
internal object SilentPcm {
    /** Los formatos que no se conocen cuentan como sonido: ante la duda, no se quita nada. */
    fun isSilent(buffer: ByteBuffer, encoding: Int): Boolean {
        val pcm = buffer.duplicate().order(ByteOrder.nativeOrder())
        return when (encoding) {
            C.ENCODING_PCM_16BIT -> pcm.quiet(Short.SIZE_BYTES) { abs(getShort(it).toInt()) < THRESHOLD * -Short.MIN_VALUE }
            C.ENCODING_PCM_24BIT -> pcm.quiet(BYTES_24) { abs(int24(it)) < THRESHOLD * MAX_24 }
            C.ENCODING_PCM_32BIT -> pcm.quiet(Int.SIZE_BYTES) { abs(getInt(it).toLong()) < THRESHOLD * -Int.MIN_VALUE.toLong() }
            C.ENCODING_PCM_FLOAT -> pcm.quiet(Float.SIZE_BYTES) { abs(getFloat(it)) < THRESHOLD }
            else -> false
        }
    }

    /** Silencio para dárselo a la salida; Media3 rechaza (y corta la música) el que no venga en este orden de bytes. */
    fun silence(bytes: Int): ByteBuffer = ByteBuffer.allocateDirect(bytes).order(ByteOrder.LITTLE_ENDIAN)

    private inline fun ByteBuffer.quiet(step: Int, below: ByteBuffer.(Int) -> Boolean): Boolean {
        if (!hasRemaining()) return false
        for (at in position()..limit() - step step step) if (!below(at)) return false
        return true
    }

    /** Los dos bytes de abajo y, encima, el de arriba con su signo. */
    private fun ByteBuffer.int24(at: Int): Int =
        (get(at + Short.SIZE_BYTES).toInt() shl Short.SIZE_BITS) or (getShort(at).toInt() and LOW_BITS)

    private const val THRESHOLD = 0.001f
    private const val BYTES_24 = 3
    private const val MAX_24 = 1 shl 23
    private const val LOW_BITS = 0xFFFF
}
