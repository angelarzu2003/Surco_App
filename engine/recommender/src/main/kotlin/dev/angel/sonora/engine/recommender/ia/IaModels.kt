package dev.angel.sonora.engine.recommender.ia

import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackSource
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.tensorflow.lite.Interpreter

/**
 * Las dos torres del modelo (`usuario.tflite` y `cancion.tflite`). Detrás de una interfaz para probar la lógica sin
 * LiteRT; la de verdad es [LiteRtTowers].
 */
internal interface IaTowers : Closeable {
    /** [history] `[historial × dim_entrada]` y [time] `[historial × escalones]`; devuelve `[historial × dim_salida]`. */
    fun user(history: FloatArray, time: FloatArray): FloatArray

    /** [vectors] `[lote × dim_entrada]`; devuelve `[lote × dim_salida]`. */
    fun songs(vectors: FloatArray): FloatArray
}

/** Las canciones del mapa (`canciones.db`): encontrar la fila de una canción y la marca de música hecha con IA. */
internal interface SongIndex : Closeable {
    /** La fila de [track] en el mapa (por YouTube, por nombre exacto o por artista principal + título base); null si no está. */
    fun row(track: Track): Int?

    /** La fila es música hecha con IA (`es_ia = 1`). */
    fun aiMade(row: Int): Boolean

    /** Claves de artistas de música con IA que se bloquean por nombre (`artista_ia`). */
    val aiArtists: Set<String>

    /** Lo que se sabe de la fila [row] (para proponerla en "Descubre con IA"); null si no existe. */
    fun song(row: Int): IaSong?
}

/** Una canción del mapa: su nombre, su video de YouTube (si se conoce) y si es música hecha con IA. */
internal data class IaSong(val row: Int, val artist: String, val title: String, val youtubeId: String?, val aiMade: Boolean)

/**
 * Filtro duro de música hecha con IA (pedido del dueño, como "No me gusta": nada lo salta). Vale para cualquier
 * candidata, esté o no en el mapa: por su fila (`es_ia`) o por su artista (completo o el principal) en `artista_ia`.
 */
internal fun SongIndex?.isAiMade(track: Track, aiArtists: Set<String>): Boolean {
    val row = this?.row(track)
    if (row != null && aiMade(row)) return true
    if (aiArtists.isEmpty()) return false
    return IaKeys.clave(track.artist) in aiArtists || IaKeys.mainArtist(track.artist) in aiArtists
}

/** El id de YouTube de una canción en línea ("youtube:abc123"); null si es de otra fuente o del teléfono. */
internal fun Track.youtubeId(): String? = RemoteTrack.parseUri(uri)?.takeIf { it.first == TrackSource.YOUTUBE }?.second

/**
 * LiteRT con el intérprete clásico, solo en CPU. La salida se toma por índice 0 (el convertidor la llama "Identity").
 * Al abrir se comprueba que las formas sean las del manifiesto: si no, no se usa (la app sigue con lo de hoy).
 */
internal class LiteRtTowers(userFile: File, songFile: File, private val manifest: IaManifest) : IaTowers {
    private val user = Interpreter(map(userFile), Interpreter.Options().setNumThreads(THREADS))
    private val song = Interpreter(map(songFile), Interpreter.Options().setNumThreads(THREADS))
    private val history = manifest.history
    private val inputDim = manifest.inputDim
    private val outputDim = manifest.outputDim

    init {
        try {
            verify(user, listOf(listOf(1, history, inputDim), listOf(1, history, manifest.timeSteps)), listOf(1, history, outputDim))
            verify(song, listOf(listOf(manifest.songBatch, inputDim)), listOf(manifest.songBatch, outputDim))
        } catch (e: IllegalStateException) {
            close()
            throw e
        }
    }

    /** Las entradas se buscan por nombre (como en el manifiesto) y si no, en el orden del manifiesto. */
    override fun user(history: FloatArray, time: FloatArray): FloatArray {
        val names = manifest.models[IaManifest.USER_MODEL]?.inputs?.map { it.name }.orEmpty()
        val inputs = arrayOfNulls<Any>(user.inputTensorCount)
        inputs[indexOf(user, names.getOrNull(0) ?: HISTORY_INPUT, 0)] = buffer(history)
        inputs[indexOf(user, names.getOrNull(1) ?: TIME_INPUT, 1)] = buffer(time)
        val out = ByteBuffer.allocateDirect(this.history * outputDim * FLOAT_BYTES).order(ByteOrder.nativeOrder())
        user.runForMultipleInputsOutputs(inputs, mapOf(0 to out))
        return floats(out)
    }

    override fun songs(vectors: FloatArray): FloatArray {
        val out = ByteBuffer.allocateDirect(manifest.songBatch * outputDim * FLOAT_BYTES).order(ByteOrder.nativeOrder())
        song.run(buffer(vectors), out)
        return floats(out)
    }

    override fun close() {
        user.close()
        song.close()
    }

    private fun verify(interpreter: Interpreter, inputs: List<List<Int>>, output: List<Int>) {
        check(interpreter.inputTensorCount == inputs.size) { "entradas: ${interpreter.inputTensorCount} en vez de ${inputs.size}" }
        val shapes = (0 until interpreter.inputTensorCount).map { interpreter.getInputTensor(it).shape().toList() }
        check(shapes.sortedBy { it.toString() } == inputs.sortedBy { it.toString() }) { "formas de entrada $shapes en vez de $inputs" }
        val outShape = interpreter.getOutputTensor(0).shape().toList()
        check(outShape == output) { "forma de salida $outShape en vez de $output" }
    }

    private fun indexOf(interpreter: Interpreter, name: String, fallback: Int): Int =
        (0 until interpreter.inputTensorCount).firstOrNull { interpreter.getInputTensor(it).name().contains(name) } ?: fallback

    private fun buffer(values: FloatArray): ByteBuffer =
        ByteBuffer.allocateDirect(values.size * FLOAT_BYTES).order(ByteOrder.nativeOrder()).apply { asFloatBuffer().put(values) }

    private fun floats(buffer: ByteBuffer): FloatArray {
        buffer.rewind()
        return FloatArray(buffer.capacity() / FLOAT_BYTES).also { buffer.asFloatBuffer().get(it) }
    }

    private fun map(file: File): ByteBuffer = java.io.RandomAccessFile(file, "r").use { raf ->
        raf.channel.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0, raf.length())
    }

    private companion object {
        const val THREADS = 2
        const val FLOAT_BYTES = 4
        const val HISTORY_INPUT = "historial"
        const val TIME_INPUT = "tiempo"
    }
}
