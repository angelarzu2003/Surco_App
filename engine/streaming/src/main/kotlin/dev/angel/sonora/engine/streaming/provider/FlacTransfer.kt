package dev.angel.sonora.engine.streaming.provider

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

/**
 * Baja un FLAC del buscador externo y no lo da por bueno hasta que está completo. Un FLAC pesa de 20 a 100 MB: si la red se
 * cortaba, se tiraba lo bajado y se empezaba de cero. Ahora se pide otra dirección ([renew]: cada una sirve una sola vez) y
 * se sigue donde iba; si el servidor no sabe continuar, se salta lo que ya se tiene.
 */
internal class FlacTransfer(
    private val maxBytes: Long,
    /** Lo que decía la página ("18 MB", redondeado); solo se usa si el servidor no dice el tamaño. */
    private val expectedBytes: Long?,
    /** Pide la dirección desde ese byte. */
    private val open: (url: String, offset: Long) -> Reply,
    private val renew: suspend () -> String,
) {
    /** Lo que contestó el servidor. [body] se abre solo si el código es bueno: con un error, leerlo falla. */
    class Reply(
        val code: Int,
        val contentRange: String?,
        val contentLength: Long?,
        val body: () -> InputStream,
        private val onClose: () -> Unit,
    ) : Closeable {
        override fun close() = onClose()
    }

    private var written = 0L
    private var total: Long? = null
    private var head = ByteArray(0)

    suspend fun copyTo(url: String, output: OutputStream, onProgress: suspend (Long) -> Unit): FlacMusicFinderProvider.StreamedDownload {
        var address = url
        var cuts = 0
        while (true) {
            try {
                network { open(address, written) }.use { receive(it, output, onProgress) }
                return FlacMusicFinderProvider.StreamedDownload(written, FlacMusicFinderProvider.flacInfo(head))
            } catch (e: CutException) {
                if (++cuts > MAX_RESUMES) throw e
            }
            delay(RESUME_WAIT * cuts)
            address = renew()
        }
    }

    private suspend fun receive(reply: Reply, output: OutputStream, onProgress: suspend (Long) -> Unit) {
        cutIf(reply.code !in OK_CODES) { "El servidor FLAC respondió HTTP ${reply.code}" }
        val range = reply.contentRange?.let(RANGE::find)
        val size = if (reply.code == PARTIAL) range?.groupValues?.get(2)?.toLongOrNull() else reply.contentLength?.takeIf { it >= 0 }
        if (size != null && size > maxBytes) throw IOException(TOO_LARGE)
        cutIf(size != null && total != null && size != total) { "El servidor FLAC dio otro archivo" }
        total = total ?: size
        val body = network(reply.body)
        if (reply.code == PARTIAL) {
            cutIf(range?.groupValues?.get(1)?.toLongOrNull() != written) { "El servidor FLAC no continuó donde iba" }
        } else {
            startOver(body, output)
        }
        copy(body, output, onProgress)
        cutIf(isIncomplete()) { "La descarga del FLAC se cortó" }
    }

    /** Desde el principio: comprueba que sea un FLAC antes de escribir nada y, si ya había una parte, se la salta. */
    private suspend fun startOver(body: InputStream, output: OutputStream) {
        val start = network { read(body, HEAD_BYTES) }
        cutIf(start.size < HEAD_BYTES || !start.copyOf(MAGIC.size).contentEquals(MAGIC)) { "Lo descargado no es un FLAC válido" }
        if (written == 0L) {
            output.write(start)
            head = start
            written = start.size.toLong()
            return
        }
        cutIf(!start.contentEquals(head)) { "El servidor FLAC dio otro archivo" }
        var left = written - start.size
        val buffer = ByteArray(BUFFER_BYTES)
        while (left > 0) {
            currentCoroutineContext().ensureActive()
            val count = network { body.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt()) }
            cutIf(count < 0) { "La descarga del FLAC se cortó" }
            left -= count
        }
    }

    private suspend fun copy(body: InputStream, output: OutputStream, onProgress: suspend (Long) -> Unit) {
        val buffer = ByteArray(BUFFER_BYTES)
        while (true) {
            // Al cancelar se deja de bajar enseguida, no al llegar al siguiente aviso de avance.
            currentCoroutineContext().ensureActive()
            val count = network { body.read(buffer) }
            if (count < 0) return
            if (written + count > maxBytes) throw IOException(TOO_LARGE)
            output.write(buffer, 0, count)
            written += count
            onProgress(written)
        }
    }

    private fun isIncomplete(): Boolean {
        val size = total
        return if (size != null) written < size else expectedBytes != null && written < expectedBytes * LABEL_MARGIN - LABEL_ROUNDING_BYTES
    }

    private fun read(body: InputStream, count: Int): ByteArray {
        val bytes = ByteArray(count)
        var size = 0
        while (size < count) {
            val read = body.read(bytes, size, count - size)
            if (read < 0) break
            size += read
        }
        return bytes.copyOf(size)
    }

    /** Un fallo del servidor o de la red se arregla pidiendo otra dirección; uno al guardar (sin espacio), no. */
    private inline fun <T> network(block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        throw CutException("Se cortó la conexión con el servidor FLAC", e)
    }

    private inline fun cutIf(condition: Boolean, message: () -> String) {
        if (condition) throw CutException(message())
    }

    private class CutException(message: String, cause: Throwable? = null) : IOException(message, cause)

    private companion object {
        const val MAX_RESUMES = 3
        val RESUME_WAIT = 2.seconds
        const val HEAD_BYTES = 64
        const val BUFFER_BYTES = 64 * 1024
        const val PARTIAL = 206
        val OK_CODES = 200..299
        val MAGIC = "fLaC".encodeToByteArray()
        val RANGE = Regex("""bytes (\d+)-\d*/(\d+|\*)""")
        const val TOO_LARGE = "El archivo FLAC supera el límite de descarga"

        /** "18 MB" puede ser 17,5 o 18,4, y con MB de 1000 o de 1024. */
        const val LABEL_MARGIN = 0.9
        const val LABEL_ROUNDING_BYTES = 500_000
    }
}
