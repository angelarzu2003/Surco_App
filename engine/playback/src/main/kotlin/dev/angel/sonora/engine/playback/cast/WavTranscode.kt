package dev.angel.sonora.engine.playback.cast

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executor

/**
 * Una canción convertida a WAV en el teléfono para los aparatos que no abren lo que da YouTube (la Xbox: "Usa una
 * configuración de codificación no admitida. 0xC00D3E84", reporte del dueño, 29/11). El AAC de YouTube viene en MP4
 * fragmentado y el resto en Opus/WebM; WAV (PCM de 16 bits) lo abre todo aparato DLNA.
 *
 * Se baja la canción comprimida, el decodificador de Android la pasa a PCM y se va escribiendo en un archivo: el aparato
 * puede empezar antes de que termine y, si pide un pedazo que todavía no está, espera. El tamaño final se calcula de la
 * duración, así que desde el principio se puede adelantar (Range).
 */
internal class WavTranscode(
    dir: File,
    private val fallbackDurationMs: Long,
    /** Título, artista y álbum dentro del WAV: el reproductor de la Xbox/Windows los muestra (antes salía "playtoreceiversource"). */
    private val tags: WavFormat.Tags = WavFormat.Tags(),
    private val download: (File) -> Unit,
) {

    val file = File(dir, "cast-${System.nanoTime()}.wav")
    private val lock = Object()
    private var total = -1L
    private var written = 0L
    private var done = false
    private var error: IOException? = null

    fun start(executor: Executor) = executor.execute(::run)

    private fun run() {
        val compressed = File(file.parentFile, file.nameWithoutExtension + ".src")
        try {
            download(compressed)
            decode(compressed)
        } catch (e: IOException) {
            fail(e)
        } catch (e: IllegalStateException) {
            // MediaCodec.CodecException es un IllegalStateException: el decodificador no pudo con el archivo.
            fail(IOException(e))
        } catch (e: IllegalArgumentException) {
            fail(IOException(e))
        } catch (
            // Cualquier otra cosa del decodificador de algún teléfono: esa canción no suena en el aparato, pero un error
            // en este hilo cerraba la app entera.
            @Suppress("TooGenericExceptionCaught") e: RuntimeException,
        ) {
            fail(IOException(e))
        } finally {
            compressed.delete()
            synchronized(lock) {
                done = true
                lock.notifyAll()
            }
        }
    }

    private fun fail(e: IOException) = synchronized(lock) {
        error = e
        lock.notifyAll()
    }

    private fun decode(source: File) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(source.path)
            val track = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IOException("Sin pista de audio")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION)
            } else {
                fallbackDurationMs * US_PER_MS
            }
            val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME) ?: throw IOException("Sin formato"))
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()
            RandomAccessFile(file, "rw").use { out -> pump(extractor, decoder, out, durationUs) }
        } finally {
            codec?.let { decoder ->
                try {
                    decoder.stop()
                } catch (_: IllegalStateException) {
                    // Ya estaba detenido.
                }
                decoder.release()
            }
            extractor.release()
        }
    }

    private fun pump(extractor: MediaExtractor, codec: MediaCodec, out: RandomAccessFile, durationUs: Long) {
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var pcm: Pcm? = null
        var outputDone = false
        while (!outputDone) {
            if (!inputDone) inputDone = feed(extractor, codec)
            val index = codec.dequeueOutputBuffer(info, TIMEOUT_US)
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED && pcm == null) pcm = begin(out, codec.outputFormat, durationUs)
            if (index >= 0) {
                val format = pcm ?: begin(out, codec.outputFormat, durationUs).also { pcm = it }
                codec.getOutputBuffer(index)?.let { buffer ->
                    buffer.position(info.offset)
                    buffer.limit(info.offset + info.size)
                    append(out, format, buffer)
                }
                codec.releaseOutputBuffer(index, false)
                outputDone = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
            }
        }
        finish(out)
    }

    /** Pasa un pedazo comprimido al decodificador; true al terminar la canción. */
    private fun feed(extractor: MediaExtractor, codec: MediaCodec): Boolean {
        val index = codec.dequeueInputBuffer(TIMEOUT_US)
        if (index < 0) return false
        val buffer = codec.getInputBuffer(index) ?: return false
        val size = extractor.readSampleData(buffer, 0)
        return if (size < 0) {
            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            true
        } else {
            codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
            extractor.advance()
            false
        }
    }

    private class Pcm(val float: Boolean, val dataBytes: Long, val headerBytes: Int)

    /** La cabecera, con el tamaño calculado de la duración (el aparato lo necesita para adelantar). */
    private fun begin(out: RandomAccessFile, format: MediaFormat, durationUs: Long): Pcm {
        val rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val float = format.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
            format.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
        val dataBytes = WavFormat.dataBytes(durationUs, rate, channels)
        val header = WavFormat.header(rate, channels, dataBytes, tags)
        out.write(header)
        synchronized(lock) {
            total = header.size + dataBytes
            written = header.size.toLong()
            lock.notifyAll()
        }
        return Pcm(float, dataBytes, header.size)
    }

    private fun append(out: RandomAccessFile, pcm: Pcm, buffer: ByteBuffer) {
        val bytes = if (pcm.float) WavFormat.floatTo16(buffer) else ByteArray(buffer.remaining()).also { buffer.get(it) }
        val room = (pcm.headerBytes + pcm.dataBytes - written).coerceAtLeast(0)
        val count = minOf(bytes.size.toLong(), room).toInt()
        if (count == 0) return
        out.write(bytes, 0, count)
        synchronized(lock) {
            written += count
            lock.notifyAll()
        }
    }

    /** Si el decodificador dio menos de lo calculado, silencio hasta el tamaño anunciado. */
    private fun finish(out: RandomAccessFile) {
        val end = synchronized(lock) { total }
        val zeros = ByteArray(COPY_BUFFER)
        var missing = end - synchronized(lock) { written }
        while (missing > 0) {
            val count = minOf(missing, zeros.size.toLong()).toInt()
            out.write(zeros, 0, count)
            synchronized(lock) {
                written += count
                lock.notifyAll()
            }
            missing -= count
        }
    }

    /** El tamaño final del WAV; espera a que el decodificador arranque. */
    fun awaitTotal(): Long = synchronized(lock) {
        val deadline = System.currentTimeMillis() + START_TIMEOUT_MS
        while (starting(deadline)) waitQuietly()
        error?.let { throw it }
        if (total < 0) throw IOException("No se pudo convertir la canción")
        total
    }

    /**
     * Espera más datos (con [lock] tomado). Al dejar de transmitir se apaga el servidor y Android interrumpe a quien
     * espera: eso no es un error, el aparato ya no pide nada. Antes la interrupción no se atrapaba y la app se cerraba
     * (cierres en otro teléfono con la 2.0.45, 29/11).
     */
    private fun waitQuietly() {
        try {
            lock.wait(WAIT_MS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException("Transmisión detenida").apply { initCause(e) }
        }
    }

    /** Todavía sin cabecera, sin error y a tiempo (se llama con [lock] tomado). */
    private fun starting(deadline: Long): Boolean = total < 0 && error == null && !done && System.currentTimeMillis() < deadline

    /** Copia [length] bytes desde [start], esperando lo que todavía no se convierte. */
    fun copyTo(out: OutputStream, start: Long, length: Long) {
        RandomAccessFile(file, "r").use { input ->
            val buffer = ByteArray(COPY_BUFFER)
            var position = start
            val end = start + length
            while (position < end) {
                val available = awaitBytes(position)
                input.seek(position)
                val count = input.read(buffer, 0, minOf(buffer.size.toLong(), available - position, end - position).toInt())
                if (count <= 0) throw IOException("Conversión cortada")
                out.write(buffer, 0, count)
                position += count
            }
        }
    }

    /** Hasta dónde está escrito el archivo, esperando que pase de [position]. */
    private fun awaitBytes(position: Long): Long = synchronized(lock) {
        var lastProgress = System.currentTimeMillis()
        var seen = written
        while (written <= position && error == null && !done) {
            waitQuietly()
            if (written != seen) {
                seen = written
                lastProgress = System.currentTimeMillis()
            } else if (System.currentTimeMillis() - lastProgress > STALL_TIMEOUT_MS) {
                throw IOException("La conversión se detuvo")
            }
        }
        error?.let { throw it }
        if (written <= position) throw IOException("Fuera de la canción")
        written
    }

    private companion object {
        const val TIMEOUT_US = 10_000L
        const val US_PER_MS = 1_000L
        const val COPY_BUFFER = 64 * 1024
        const val WAIT_MS = 250L

        /** Bajar la canción y arrancar el decodificador; con la red lenta puede tardar. */
        const val START_TIMEOUT_MS = 45_000L
        const val STALL_TIMEOUT_MS = 30_000L
    }
}

/** El formato WAV (PCM de 16 bits, little-endian) sin nada de Android: se prueba en la PC. */
internal object WavFormat {
    const val HEADER_BYTES = 44
    private const val BYTES_PER_SAMPLE = 2
    private const val BITS_PER_SAMPLE = 16
    private const val US_PER_SECOND = 1_000_000L
    private const val FMT_CHUNK = 16
    private const val PCM = 1
    private const val MAX_16 = 32_767f

    /** "RIFF" y su tamaño: el resto del archivo cuenta desde ahí. */
    private const val RIFF_PREAMBLE = 8
    private const val CHUNK_HEADER = 8
    private const val LIST_TYPE = 4
    private const val MAX_TAG_CHARS = 200
    private const val ZERO: Byte = 0

    /** Bytes de audio para [durationUs] (por canal y muestra, 2 bytes). */
    fun dataBytes(durationUs: Long, rate: Int, channels: Int): Long =
        durationUs.coerceAtLeast(0) * rate / US_PER_SECOND * channels * BYTES_PER_SAMPLE

    /** Lo que se muestra en el aparato; [cover] es la portada en JPEG. */
    class Tags(val title: String = "", val artist: String = "", val album: String = "", val cover: ByteArray? = null)

    /**
     * La cabecera: formato, etiquetas (LIST INFO: INAM título, IART artista, IPRD álbum) y el comienzo del audio. Sin
     * etiquetas mide [HEADER_BYTES].
     */
    fun header(rate: Int, channels: Int, dataBytes: Long, tags: Tags = Tags()): ByteArray {
        val info = info(tags) + id3(tags)
        val size = HEADER_BYTES + info.size
        return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt((size - RIFF_PREAMBLE + dataBytes).toInt())
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(FMT_CHUNK)
            putShort(PCM.toShort())
            putShort(channels.toShort())
            putInt(rate)
            putInt(rate * channels * BYTES_PER_SAMPLE)
            putShort((channels * BYTES_PER_SAMPLE).toShort())
            putShort(BITS_PER_SAMPLE.toShort())
            put(info)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataBytes.toInt())
        }.array()
    }

    /** "LIST" + tamaño + "INFO" y un trozo por etiqueta (texto terminado en 0, de largo par); vacío sin etiquetas. */
    private fun info(tags: Tags): ByteArray {
        val chunks = listOf("INAM" to tags.title, "IART" to tags.artist, "IPRD" to tags.album)
            .filter { it.second.isNotBlank() }
            .map { (id, text) ->
                val bytes = text.take(MAX_TAG_CHARS).toByteArray(Charsets.UTF_8) + ZERO
                val padded = if (bytes.size % 2 == 0) bytes else bytes + ZERO
                ByteBuffer.allocate(CHUNK_HEADER + padded.size).order(ByteOrder.LITTLE_ENDIAN).apply {
                    put(id.toByteArray(Charsets.US_ASCII))
                    putInt(bytes.size)
                    put(padded)
                }.array()
            }
        if (chunks.isEmpty()) return ByteArray(0)
        val body = chunks.fold(ByteArray(0)) { all, chunk -> all + chunk }
        return ByteBuffer.allocate(CHUNK_HEADER + LIST_TYPE + body.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("LIST".toByteArray(Charsets.US_ASCII))
            putInt(LIST_TYPE + body.size)
            put("INFO".toByteArray(Charsets.US_ASCII))
            put(body)
        }.array()
    }

    /**
     * La portada (y los datos) como etiqueta ID3v2.3 en un trozo "id3 ", como la guardan los MP3. La Xbox muestra lo
     * que trae el archivo y no lo que se le manda aparte (sin LIST INFO salía "playtoreceiversource"): la dirección de
     * la portada la recibía pero no la mostraba (17/12). Quien no entienda el trozo lo salta. Vacío sin portada.
     */
    private fun id3(tags: Tags): ByteArray {
        val cover = tags.cover?.takeIf { it.isNotEmpty() } ?: return ByteArray(0)
        val frames = listOf("TIT2" to tags.title, "TPE1" to tags.artist, "TALB" to tags.album)
            .filter { it.second.isNotBlank() }
            .map { (id, text) -> id3Frame(id, byteArrayOf(UTF16) + utf16(text.take(MAX_TAG_CHARS))) } +
            id3Frame("APIC", byteArrayOf(LATIN1) + JPEG_MIME + ZERO + FRONT_COVER + ZERO + cover)
        val body = frames.fold(ByteArray(0)) { all, frame -> all + frame }
        val tag = "ID3".toByteArray(Charsets.US_ASCII) + byteArrayOf(ID3_VERSION, ZERO, ZERO) + syncsafe(body.size) + body
        val padded = if (tag.size % 2 == 0) tag else tag + ZERO
        return ByteBuffer.allocate(CHUNK_HEADER + padded.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("id3 ".toByteArray(Charsets.US_ASCII))
            putInt(tag.size)
            put(padded)
        }.array()
    }

    /** Un cuadro ID3v2.3: nombre, tamaño (big-endian, normal), banderas en 0 y el contenido. */
    private fun id3Frame(id: String, content: ByteArray): ByteArray =
        ByteBuffer.allocate(ID3_FRAME_HEADER + content.size).order(ByteOrder.BIG_ENDIAN).apply {
            put(id.toByteArray(Charsets.US_ASCII))
            putInt(content.size)
            putShort(0)
            put(content)
        }.array()

    /** UTF-16 con marca de orden (sirve para japonés, coreano…) y terminado en 0. */
    private fun utf16(text: String): ByteArray = text.toByteArray(Charsets.UTF_16LE).let { byteArrayOf(BOM_FF, BOM_FE) + it + ZERO + ZERO }

    /** El tamaño de la etiqueta en 4 bytes de 7 bits. */
    private fun syncsafe(size: Int): ByteArray = ByteArray(SYNCSAFE_BYTES) { i ->
        ((size shr (SEVEN_BITS * (SYNCSAFE_BYTES - 1 - i))) and LOW_SEVEN).toByte()
    }

    private const val ID3_VERSION: Byte = 3
    private const val ID3_FRAME_HEADER = 10
    private const val LATIN1: Byte = 0
    private const val UTF16: Byte = 1
    private const val FRONT_COVER: Byte = 3
    private const val BOM_FF: Byte = -1
    private const val BOM_FE: Byte = -2
    private const val SYNCSAFE_BYTES = 4
    private const val SEVEN_BITS = 7
    private const val LOW_SEVEN = 0x7F
    private val JPEG_MIME = "image/jpeg".toByteArray(Charsets.US_ASCII)

    /** Muestras flotantes (-1..1) del decodificador a 16 bits. */
    fun floatTo16(buffer: ByteBuffer): ByteArray {
        val floats = buffer.order(ByteOrder.nativeOrder()).asFloatBuffer()
        val out = ByteBuffer.allocate(floats.remaining() * BYTES_PER_SAMPLE).order(ByteOrder.LITTLE_ENDIAN)
        while (floats.hasRemaining()) out.putShort((floats.get().coerceIn(-1f, 1f) * MAX_16).toInt().toShort())
        return out.array()
    }
}
