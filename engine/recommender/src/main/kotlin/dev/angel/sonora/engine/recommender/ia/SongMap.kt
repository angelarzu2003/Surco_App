package dev.angel.sonora.engine.recommender.ia

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * `mapa.bin`: el vector fijo de cada canción del mapa, en int8 con una escala por fila. Little-endian:
 * `SURCOIA1`, `int32 formato`, `int32 N`, `int32 D`, `float32 escala[N]`, `int8 datos[N*D]`. Se lee mapeado (no entra
 * entero a la memoria de la app).
 */
internal class SongMap(private val buffer: ByteBuffer) {
    val rows: Int
    val dim: Int
    private val scalesAt: Int
    private val dataAt: Int

    init {
        buffer.order(ByteOrder.LITTLE_ENDIAN)
        // Byte a byte: ByteBuffer.get(índice, arreglo) solo existe desde Android 13.
        val magic = ByteArray(MAGIC.size) { buffer.get(it) }
        if (!magic.contentEquals(MAGIC)) throw IOException("mapa.bin: no empieza con SURCOIA1")
        val format = buffer.getInt(MAGIC.size)
        if (format != FORMAT) throw IOException("mapa.bin: formato $format desconocido")
        rows = buffer.getInt(MAGIC.size + INT_BYTES)
        dim = buffer.getInt(MAGIC.size + 2 * INT_BYTES)
        scalesAt = MAGIC.size + HEADER_INTS * INT_BYTES
        dataAt = scalesAt + rows * FLOAT_BYTES
        if (rows < 0 || dim <= 0 || buffer.capacity().toLong() < dataAt.toLong() + rows.toLong() * dim) {
            throw IOException("mapa.bin: tamaño que no cuadra ($rows × $dim)")
        }
    }

    /** El vector de la fila [row], escrito en [into] desde [offset]: `datos[f*D + j] * escala[f]`. */
    fun vector(row: Int, into: FloatArray, offset: Int = 0) {
        require(row in 0 until rows) { "fila $row fuera del mapa" }
        val scale = buffer.getFloat(scalesAt + row * FLOAT_BYTES)
        val start = dataAt + row * dim
        for (j in 0 until dim) into[offset + j] = buffer.get(start + j) * scale
    }

    companion object {
        private val MAGIC = "SURCOIA1".toByteArray(Charsets.US_ASCII)
        private const val FORMAT = 1
        private const val INT_BYTES = 4
        private const val FLOAT_BYTES = 4
        private const val HEADER_INTS = 3

        /** Mapeado de solo lectura: Android no lo carga entero, lo trae de a páginas cuando se lee. */
        fun open(file: File): SongMap = RandomAccessFile(file, "r").use { raf ->
            SongMap(raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, raf.length()))
        }
    }
}
