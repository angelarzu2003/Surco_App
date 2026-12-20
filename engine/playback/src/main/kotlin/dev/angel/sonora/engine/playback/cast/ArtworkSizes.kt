package dev.angel.sonora.engine.playback.cast

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt

/**
 * La portada en las medidas que pide DLNA para los aparatos: JPEG_TN (hasta 160 × 160, la que todos deben aceptar) y
 * JPEG_SM (hasta 640 × 480, para las pantallas grandes). Siempre JPEG de verdad: la original puede ser PNG o WebP.
 */
internal object ArtworkSizes {
    const val SMALL_PROFILE = "JPEG_TN"
    const val LARGE_PROFILE = "JPEG_SM"
    private const val SMALL = 160
    private const val LARGE_WIDTH = 640
    private const val LARGE_HEIGHT = 480
    private const val QUALITY = 88

    class Covers(val small: File, val large: File)

    /** Las dos medidas de la imagen [bytes], guardadas en [dir] con el nombre [key] (si ya estaban, se reusan). */
    fun make(bytes: ByteArray, dir: File, key: String): Covers {
        val small = File(dir, "$key-tn.jpg")
        val large = File(dir, "$key-sm.jpg")
        if (small.length() > 0 && large.length() > 0) return Covers(small, large)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("No es una imagen")
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, LARGE_WIDTH, LARGE_HEIGHT)
        }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: throw IOException("No se pudo leer la imagen")
        try {
            write(bitmap, SMALL, SMALL, small)
            write(bitmap, LARGE_WIDTH, LARGE_HEIGHT, large)
        } finally {
            bitmap.recycle()
        }
        return Covers(small, large)
    }

    /** La medida que cabe en [maxWidth] × [maxHeight] sin deformarla ni agrandarla. */
    fun fit(width: Int, height: Int, maxWidth: Int, maxHeight: Int): Pair<Int, Int> {
        val scale = minOf(1f, maxWidth.toFloat() / width, maxHeight.toFloat() / height)
        return (width * scale).roundToInt().coerceAtLeast(1) to (height * scale).roundToInt().coerceAtLeast(1)
    }

    /** Cuánto se achica al leerla (potencia de 2) sin bajar de lo que hace falta: no carga en memoria una foto enorme. */
    fun sampleSize(width: Int, height: Int, needWidth: Int, needHeight: Int): Int {
        var sample = 1
        while (width / (sample * 2) >= needWidth && height / (sample * 2) >= needHeight) sample *= 2
        return sample
    }

    private fun write(bitmap: Bitmap, maxWidth: Int, maxHeight: Int, file: File) {
        val (width, height) = fit(bitmap.width, bitmap.height, maxWidth, maxHeight)
        val scaled = if (width == bitmap.width &&
            height == bitmap.height
        ) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, width, height, true)
        }
        try {
            file.outputStream().use {
                if (!scaled.compress(Bitmap.CompressFormat.JPEG, QUALITY, it)) throw IOException("No se pudo guardar")
            }
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }
}
