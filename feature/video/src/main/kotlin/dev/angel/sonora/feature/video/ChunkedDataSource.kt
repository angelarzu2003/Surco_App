package dev.angel.sonora.feature.video

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import kotlin.math.min

/**
 * Pide el archivo por partes. YouTube frena las descargas "desde aquí hasta el final" casi a la velocidad del video
 * (2–3 Mbit/s: el video tarda en arrancar y se corta), pero entrega rápido los pedazos de hasta ~10 MB. El
 * reproductor ve un solo archivo; por debajo se piden trozos de [chunkBytes] uno tras otro.
 */
@OptIn(UnstableApi::class)
internal class ChunkedDataSource(private val upstream: DataSource, private val chunkBytes: Long) : DataSource {

    private var spec: DataSpec? = null
    private var position = 0L

    /** Lo que falta de lo que pidió el reproductor; [C.LENGTH_UNSET] = hasta el final. */
    private var remaining = C.LENGTH_UNSET.toLong()
    private var chunkLeft = 0L
    private var lastChunk = false

    override fun addTransferListener(transferListener: TransferListener) = upstream.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        position = dataSpec.position
        remaining = dataSpec.length
        lastChunk = false
        openChunk()
        // "Content-Range: bytes 0-4194303/52428800": con el tamaño total, el reproductor sabe cuánto mide el archivo.
        if (remaining == C.LENGTH_UNSET.toLong()) {
            remaining = totalLength()?.let { it - position } ?: if (lastChunk) chunkLeft else C.LENGTH_UNSET.toLong()
        }
        return remaining
    }

    private fun totalLength(): Long? = upstream.responseHeaders.entries
        .firstOrNull { it.key.equals("Content-Range", ignoreCase = true) }
        ?.value?.firstOrNull()
        ?.substringAfterLast('/')
        ?.trim()
        ?.toLongOrNull()

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (!hasMore()) return C.RESULT_END_OF_INPUT
        val read = upstream.read(buffer, offset, min(length.toLong(), chunkLeft).toInt())
        if (read != C.RESULT_END_OF_INPUT) {
            position += read
            chunkLeft -= read
            if (remaining != C.LENGTH_UNSET.toLong()) remaining -= read
        }
        return read
    }

    /** Queda algo por leer: en el trozo abierto o en el siguiente (que se abre aquí). */
    private fun hasMore(): Boolean = when {
        remaining == 0L -> false

        chunkLeft > 0L -> true

        lastChunk -> false

        else -> {
            upstream.close()
            openChunk()
        }
    }

    /** Abre el siguiente trozo; false si ya no hay más (el anterior terminaba justo en el final). */
    private fun openChunk(): Boolean {
        val base = spec ?: return false
        val wanted = if (remaining == C.LENGTH_UNSET.toLong()) chunkBytes else min(chunkBytes, remaining)
        val opened = try {
            upstream.open(base.subrange(position - base.position, wanted))
        } catch (e: HttpDataSource.InvalidResponseCodeException) {
            // 416: se pidió desde el final exacto del archivo; no es un error, es que ya no queda nada.
            if (e.responseCode == RANGE_NOT_SATISFIABLE && position > base.position) {
                lastChunk = true
                chunkLeft = 0
                return false
            }
            throw e
        }
        chunkLeft = if (opened == C.LENGTH_UNSET.toLong()) wanted else opened
        // El servidor dio menos de lo pedido: es el último trozo del archivo.
        lastChunk = opened != C.LENGTH_UNSET.toLong() && opened < wanted
        return true
    }

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        spec = null
        upstream.close()
    }

    class Factory(private val upstream: DataSource.Factory, private val chunkBytes: Long) : DataSource.Factory {
        override fun createDataSource(): DataSource = ChunkedDataSource(upstream.createDataSource(), chunkBytes)
    }

    private companion object {
        const val RANGE_NOT_SATISFIABLE = 416
    }
}
