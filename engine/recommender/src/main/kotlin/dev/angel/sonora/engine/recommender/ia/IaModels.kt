package dev.angel.sonora.engine.recommender.ia

import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.model.TrackSource
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.BitSet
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

    /** Escuchas de la fila en los datos públicos (corrección de popularidad); null si la base no lo dice. */
    fun plays(row: Int): Long? = null

    /** Datos de audio de AcousticBrainz de la fila (tabla `audio`, solo en los modelos nuevos); null si no hay. */
    fun audio(row: Int): IaAudio? = null

    /** Las [limit] filas más escuchadas cuyo artista principal es [mainArtist] (clave de [IaKeys.mainArtist]; mejora 5.2). */
    fun artistTop(mainArtist: String, limit: Int): List<Int> = emptyList()

    /** El modelo trae la tabla `idioma` (los viejos no: sin estaciones por idioma). */
    val hasLanguages: Boolean get() = false

    /** El idioma del disco de la fila (ISO 639-3, tabla `idioma`, mejora 5.4); null si no se sabe. */
    fun language(row: Int): String? = null

    /** Las filas de un idioma; null si el modelo no trae la tabla `idioma` (modelo viejo: no hay estaciones). */
    fun languageRows(code: String): BitSet? = null

    /** Las filas de un idioma que suenan sin buscarlas (con su video de YouTube): las candidatas de su estación. */
    fun playableLanguageRows(code: String): BitSet? = languageRows(code)

    /** Todos los idiomas del modelo; null sin tabla `idioma`. */
    fun languages(): List<String>? = null
}

/**
 * Lo que AcousticBrainz midió de una canción del mapa (tabla `audio` de `canciones.db`). [key] 0 = Do … 11 = Si, como
 * `TrackFeatures`. Los demás van de 0 a 100 (probabilidades de sus clasificadores): son orientativos, una señal suave.
 */
internal data class IaAudio(
    val bpm: Float,
    val key: Int,
    val major: Boolean,
    val danceable: Int,
    val happy: Int,
    val sad: Int,
    val relaxed: Int,
    val aggressive: Int,
    val party: Int,
    val acoustic: Int,
    val electronic: Int,
    val voice: Int,
    val bright: Int,
)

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

/**
 * La canción del mapa como [Track] solo para el historial de la IA (nunca se guarda ni se muestra): las semillas de la
 * radio de un artista no siempre tienen video de YouTube. Id negativo para no chocar con uno de la base.
 */
internal fun IaSong.asSeed(): Track = Track(
    id = TrackId(-1L - row),
    source = TrackSource.YOUTUBE,
    uri = youtubeId?.let { RemoteTrack.remoteUri(TrackSource.YOUTUBE, it) } ?: "ia:$row",
    title = title,
    artist = artist,
    album = "",
    albumId = null,
    durationMs = 0,
    trackNumber = null,
    year = null,
    genre = null,
    folder = null,
    mimeType = null,
    bitrateKbps = null,
    sampleRateHz = null,
    bitDepth = null,
    sizeBytes = null,
    artworkUri = null,
    dateAddedEpochSec = 0,
    liked = false,
)

/** La canción del mapa como resultado en línea de YouTube (sin video conocido, null: no se puede poner sin buscarla). */
internal fun IaSong.toRemote(): RemoteTrack? = youtubeId?.let { id ->
    RemoteTrack(TrackSource.YOUTUBE, id, title, artist, durationMs = 0, artworkUrl = "https://i.ytimg.com/vi/$id/hqdefault.jpg")
}

/** El id de YouTube de una canción en línea ("youtube:abc123"); null si es de otra fuente o del teléfono. */
internal fun Track.youtubeId(): String? = RemoteTrack.parseUri(uri)?.takeIf { it.first == TrackSource.YOUTUBE }?.second

/**
 * LiteRT con el intérprete clásico, solo en CPU. La salida se toma por índice 0 (el convertidor la llama "Identity").
 * Al abrir se comprueba que las formas sean las del manifiesto: si no, no se usa (la app sigue con lo de hoy).
 * Cada torre llega como búfer: el archivo mapeado o, si va cifrada ([secret]), descifrada en memoria; esa se llena
 * con ceros al cerrar.
 */
internal class LiteRtTowers(
    private val userModel: ByteBuffer,
    private val songModel: ByteBuffer,
    private val manifest: IaManifest,
    private val secret: Boolean = false,
) : IaTowers {
    private val user = Interpreter(userModel, Interpreter.Options().setNumThreads(THREADS))
    private val song = Interpreter(songModel, Interpreter.Options().setNumThreads(THREADS))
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
        if (secret) {
            wipe(userModel)
            wipe(songModel)
        }
    }

    /** Solo lo descifrado: el archivo mapeado es de solo lectura y no tiene nada secreto. */
    private fun wipe(buffer: ByteBuffer) {
        if (buffer.isReadOnly) return
        val zeros = ByteArray(WIPE_CHUNK)
        buffer.clear()
        while (buffer.hasRemaining()) buffer.put(zeros, 0, minOf(zeros.size, buffer.remaining()))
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

    companion object {
        private const val THREADS = 2
        private const val WIPE_CHUNK = 64 * 1024

        /**
         * Las torres de [dir]. Las que el manifiesto marca como cifradas se descifran en memoria con [key] (nunca se
         * escriben a disco); las demás se mapean del archivo, como siempre. Lanza `AEADBadTagException` si la llave,
         * la versión o el archivo no coinciden.
         */
        fun open(dir: File, manifest: IaManifest, key: ByteArray?, encryptedFile: (String) -> File = { File(dir, it) }): LiteRtTowers {
            val encrypted = manifest.encryption?.files.orEmpty().toSet()
            fun model(name: String): ByteBuffer = if (name in encrypted) {
                val aesKey = checkNotNull(key) { "falta la llave del modelo" }
                IaCrypto.decrypt(encryptedFile(name).readBytes(), aesKey, IaCrypto.aad(manifest.version, name))
            } else {
                map(File(dir, name))
            }
            val user = model(USER_FILE)
            val song = model(SONG_FILE)
            return LiteRtTowers(user, song, manifest, secret = encrypted.isNotEmpty())
        }

        private fun map(file: File): ByteBuffer = java.io.RandomAccessFile(file, "r").use { raf ->
            raf.channel.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0, raf.length())
        }

        const val USER_FILE = "usuario.tflite"
        const val SONG_FILE = "cancion.tflite"

        private const val FLOAT_BYTES = 4
        private const val HISTORY_INPUT = "historial"
        private const val TIME_INPUT = "tiempo"
    }
}
