package dev.angel.sonora.engine.recommender.ia

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.BitSet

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
        // Todo en Long: con un encabezado dañado o manipulado, `rows * 4` en Int daba la vuelta a negativo, pasaba esta
        // comprobación y la app se cerraba después al recomendar (posición negativa en el búfer).
        val scalesEnd = scalesAt + rows.toLong() * FLOAT_BYTES
        if (rows < 0 || dim !in 1..MAX_DIM || buffer.capacity().toLong() < scalesEnd + rows.toLong() * dim) {
            throw IOException("mapa.bin: tamaño que no cuadra ($rows × $dim)")
        }
        // Cabe en Int: es menor que la capacidad del búfer.
        dataAt = scalesEnd.toInt()
    }

    /** El vector de la fila [row], escrito en [into] desde [offset]: `datos[f*D + j] * escala[f]`. */
    fun vector(row: Int, into: FloatArray, offset: Int = 0) {
        require(row in 0 until rows) { "fila $row fuera del mapa" }
        val scale = buffer.getFloat(scalesAt + row * FLOAT_BYTES)
        val start = dataAt + row * dim
        for (j in 0 until dim) into[offset + j] = buffer.get(start + j) * scale
    }

    /**
     * Las [limit] filas cuyo vector apunta más hacia [query] (coseno; la escala de cada fila no cambia la dirección), sin
     * las de [skip] y, con [only], solo entre sus filas (las de un idioma, mejora 5.4). Recorre todo el mapa por bloques:
     * unos cientos de MB leídos de corrido, en segundo plano.
     */
    fun nearest(query: FloatArray, limit: Int, skip: Set<Int>, only: BitSet? = null): List<Int> {
        val queryNorm = kotlin.math.sqrt(query.fold(0f) { sum, v -> sum + v * v })
        if (queryNorm == 0f || rows == 0) return emptyList()
        val best = java.util.PriorityQueue<Pair<Int, Float>>(limit + 1, compareBy { it.second })
        val block = ByteArray(dim * BLOCK_ROWS)
        val reader = buffer.duplicate()
        var row = 0
        while (row < rows) {
            val count = minOf(BLOCK_ROWS, rows - row)
            reader.position(dataAt + row * dim)
            reader.get(block, 0, count * dim)
            for (i in 0 until count) {
                if (only != null && !only.get(row + i)) continue
                val similarity = cosine(query, queryNorm, block, i * dim)
                val qualifies = best.size < limit || similarity > (best.peek()?.second ?: Float.NEGATIVE_INFINITY)
                // [skip] se mira solo para las pocas filas que entrarían: preguntarlo en cada una de los millones de
                // filas creaba un Integer por fila (el Set es de objetos) en cada recorrido del mapa.
                if (qualifies && row + i !in skip) {
                    best.add(row + i to similarity)
                    if (best.size > limit) best.poll()
                }
            }
            row += count
        }
        return best.sortedByDescending { it.second }.map { it.first }
    }

    private fun cosine(query: FloatArray, queryNorm: Float, block: ByteArray, offset: Int): Float {
        var dot = 0f
        var norm = 0f
        for (j in 0 until dim) {
            val v = block[offset + j].toFloat()
            dot += query[j] * v
            norm += v * v
        }
        return if (norm == 0f) 0f else dot / (queryNorm * kotlin.math.sqrt(norm))
    }

    companion object {
        /** Filas que se leen de una vez al buscar las más parecidas. */
        private const val BLOCK_ROWS = 4_096
        private val MAGIC = "SURCOIA1".toByteArray(Charsets.US_ASCII)
        private const val FORMAT = 1
        private const val INT_BYTES = 4
        private const val FLOAT_BYTES = 4
        private const val HEADER_INTS = 3

        /** Tope de la dimensión: el bloque de lectura ocupa `dim × BLOCK_ROWS` bytes (como mucho 16 MB). */
        private const val MAX_DIM = 4_096

        /** Mapeado de solo lectura: Android no lo carga entero, lo trae de a páginas cuando se lee. */
        fun open(file: File): SongMap = RandomAccessFile(file, "r").use { raf ->
            SongMap(raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, raf.length()))
        }
    }
}
