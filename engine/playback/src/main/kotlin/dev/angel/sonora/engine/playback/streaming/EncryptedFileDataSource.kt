package dev.angel.sonora.engine.playback.streaming

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import dev.angel.sonora.core.security.DownloadCipher
import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel

/** Lee una descarga cifrada (`.senc`) descifrando al vuelo solo los segmentos que pide el reproductor (no es de red). */
@OptIn(UnstableApi::class)
internal class EncryptedFileDataSource(private val cipher: DownloadCipher) : BaseDataSource(false) {

    private var channel: SeekableByteChannel? = null
    private var uri: Uri? = null
    private var remaining = 0L
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)
        val path = dataSpec.uri.path ?: throw DataSourceException(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND)
        val opening = cipher.openDecrypting(File(path))
        channel = opening
        val size = opening.size()
        if (dataSpec.position > size) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        opening.position(dataSpec.position)
        remaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length else size - dataSpec.position
        opened = true
        transferStarted(dataSpec)
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val read = channel?.read(ByteBuffer.wrap(buffer, offset, minOf(length.toLong(), remaining).toInt())) ?: -1
        if (read < 0) return C.RESULT_END_OF_INPUT
        remaining -= read
        bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        try {
            channel?.close()
        } finally {
            channel = null
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }
}

/** Manda las descargas cifradas a [encrypted] y todo lo demás (archivos, contenido, HTTP con caché) a [plain]. */
@OptIn(UnstableApi::class)
internal class RoutingDataSource(private val plain: DataSource, private val encrypted: DataSource) : DataSource {
    private var current: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) {
        plain.addTransferListener(transferListener)
        encrypted.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val isEncryptedFile = dataSpec.uri.scheme == "file" && DownloadCipher.isEncrypted(dataSpec.uri.path.orEmpty())
        val source = if (isEncryptedFile) encrypted else plain
        current = source
        return source.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = current?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT

    override fun getUri(): Uri? = current?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = current?.responseHeaders.orEmpty()

    override fun close() {
        try {
            current?.close()
        } finally {
            current = null
        }
    }
}
