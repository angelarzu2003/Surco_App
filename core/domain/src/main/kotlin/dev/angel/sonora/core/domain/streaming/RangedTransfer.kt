package dev.angel.sonora.core.domain.streaming

import java.io.Closeable
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

/** Lo que un servidor respondió a un pedido con `Range`. */
class RangedReply(val code: Int, val contentRange: String?, val contentLength: Long?, val body: InputStream) : Closeable {
    override fun close() = body.close()
}

/** El archivo no quedó entero o el servidor mandó otra parte: seguir escribiendo lo corrompería. */
class IncompleteTransferException(message: String) : IOException(message)

/**
 * Baja un archivo en bloques con `Range` y solo termina si quedó completo: un bloque corto no es el final mientras el
 * servidor diga que falta, y una falla de red sigue desde el último byte escrito (el destino solo avanza, por eso un
 * archivo cifrado al escribir también puede continuar).
 *
 * [expectedBytes] es el tamaño que anunció la fuente: puede ser aproximado, así que solo se usa si el servidor no dice
 * ninguno. [canResume] descarta las fallas que no tiene sentido repetir (espacio, tipo de archivo…).
 */
class RangedTransfer(
    private val chunkBytes: Long,
    private val expectedBytes: Long? = null,
    private val canResume: (IOException) -> Boolean = { true },
    private val pauseMs: Long = DEFAULT_PAUSE_MS,
) {

    /**
     * Devuelve los bytes escritos en [sink]. [open] pide de `start` a `end` (inclusive) y lanza excepción si el código no
     * es 200, 206 o 416; [write] copia el cuerpo (`offset` = bytes anteriores) y [onTotal] avisa el tamaño real.
     */
    suspend fun copyTo(
        sink: OutputStream,
        open: suspend (start: Long, end: Long) -> RangedReply,
        onTotal: suspend (Long) -> Unit = {},
        write: suspend (input: InputStream, sink: OutputStream, offset: Long) -> Unit = { input, out, _ -> input.copyTo(out) },
    ): Long {
        val out = CountingSink(sink)
        var total: Long? = null
        var failures = 0
        var finished = false
        while (!finished) {
            currentCoroutineContext().ensureActive()
            val start = out.count
            try {
                val step = open(start, start + chunkBytes - 1).use { reply -> receive(reply, total, out, onTotal, write) }
                total = step.total
                finished = step.finished
                if (!finished && out.count == start) throw IOException("El servidor no mandó datos")
                failures = 0
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                failures = if (out.count > start) 1 else failures + 1
                val resumable = !out.failed && e !is IncompleteTransferException && canResume(e)
                if (!resumable || failures >= MAX_FAILURES) throw e
                delay(pauseMs * failures)
            }
        }
        checkComplete(out.count, total)
        return out.count
    }

    private suspend fun receive(
        reply: RangedReply,
        known: Long?,
        out: CountingSink,
        onTotal: suspend (Long) -> Unit,
        write: suspend (InputStream, OutputStream, Long) -> Unit,
    ): Step {
        val start = out.count
        return when (reply.code) {
            HTTP_OK -> {
                // Sin soporte de rangos trae el archivo desde cero: agregarlo a lo ya escrito lo corrompería.
                if (start > 0) incomplete("El servidor ignoró el rango")
                write(reply.body, out, 0)
                Step(reply.contentLength?.takeIf { it >= 0 } ?: known, finished = true)
            }

            HTTP_PARTIAL -> {
                val range = reply.contentRange?.let(::parseContentRange)
                if (range != null && range.start != start) incomplete("El servidor mandó otra parte del archivo")
                val total = range?.total ?: known
                if (total != null && total != known) onTotal(total)
                write(reply.body, out, start)
                Step(total, finished = if (total != null) out.count >= total else out.count - start < chunkBytes)
            }

            // Pedir más allá del final: el tamaño era múltiplo exacto del bloque.
            HTTP_RANGE_NOT_SATISFIABLE -> Step(known, finished = true)

            else -> throw IOException("HTTP ${reply.code}")
        }
    }

    private fun checkComplete(written: Long, total: Long?) {
        when {
            written == 0L -> incomplete("Descarga vacía")

            total != null && written != total -> incomplete("Descarga incompleta: $written de $total bytes")

            total == null && expectedBytes != null && written < expectedBytes * MIN_EXPECTED_PERCENT / PERCENT ->
                incomplete("Descarga incompleta: $written de unos $expectedBytes bytes")
        }
    }

    private fun incomplete(message: String): Nothing = throw IncompleteTransferException(message)

    private class Step(val total: Long?, val finished: Boolean)

    /** Cuenta lo que de verdad se escribió; si el destino falló, continuar dejaría un hueco. */
    private class CountingSink(sink: OutputStream) : FilterOutputStream(sink) {
        var count = 0L
            private set
        var failed = false
            private set

        override fun write(b: Int) = guarded(1) { out.write(b) }

        override fun write(b: ByteArray, off: Int, len: Int) = guarded(len) { out.write(b, off, len) }

        private inline fun guarded(length: Int, block: () -> Unit) {
            try {
                block()
            } catch (e: IOException) {
                failed = true
                throw e
            }
            count += length
        }
    }

    private companion object {
        const val HTTP_OK = 200
        const val HTTP_PARTIAL = 206
        const val HTTP_RANGE_NOT_SATISFIABLE = 416
        const val MAX_FAILURES = 3
        const val DEFAULT_PAUSE_MS = 1_000L
        const val MIN_EXPECTED_PERCENT = 90
        const val PERCENT = 100
    }
}

/** "bytes 0-4194303/52428800" → inicio y total (null si es "*"). null si no se entiende. */
internal fun parseContentRange(header: String): ContentRange? {
    val match = CONTENT_RANGE.matchEntire(header.trim()) ?: return null
    return ContentRange(start = match.groupValues[1].toLongOrNull() ?: return null, total = match.groupValues[2].toLongOrNull())
}

internal data class ContentRange(val start: Long, val total: Long?)

private val CONTENT_RANGE = Regex("""bytes\s+(\d+)-\d+/(\d+|\*)""", RegexOption.IGNORE_CASE)
