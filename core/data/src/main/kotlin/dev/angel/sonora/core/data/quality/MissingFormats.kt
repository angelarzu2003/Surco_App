package dev.angel.sonora.core.data.quality

import android.os.Build
import androidx.core.net.toUri
import dev.angel.sonora.core.data.library.AudioDocument
import dev.angel.sonora.core.data.library.AudioTagReader
import dev.angel.sonora.core.data.library.AudioTags
import dev.angel.sonora.core.database.dao.QualityDao
import dev.angel.sonora.core.database.entity.DownloadEntity
import dev.angel.sonora.core.database.entity.QualityRow
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.nullOnFault
import dev.angel.sonora.core.domain.model.AudioCodec
import dev.angel.sonora.core.domain.model.DownloadedFile
import dev.angel.sonora.core.domain.model.QualityClassifier
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.repository.DownloadStore
import dev.angel.sonora.core.security.DownloadCipher
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Las descargas que se recuperan de la carpeta de Surco al reinstalar no siempre saben su formato (sin la duración no se
 * pueden calcular sus kbps, y nadie guardó sus bits). Lo dice el propio archivo, y también cuánto dura.
 */
@Singleton
class MissingFormats @Inject constructor(
    private val dao: QualityDao,
    private val downloads: DownloadStore,
    private val tags: AudioTagReader,
) {
    /** Las que ya se leyeron: si un archivo no lo dice, no se le pregunta cada vez que se abre la pantalla. */
    private val seen = ConcurrentHashMap.newKeySet<String>()

    suspend fun read() {
        dao.withoutFormat().forEach { row ->
            val file = row.download ?: return@forEach
            val path = file.path ?: return@forEach
            // Las cifradas solo las abre el reproductor, y al bajarlas se guardó su formato.
            if (file.formatUnknown(row) && !DownloadCipher.isEncrypted(path) && seen.add(path)) {
                nullOnFault(ErrorCode.LIBRARY_TAGS) { read(row, file, path) }
            }
        }
    }

    /** Los bits y la frecuencia de un archivo Android los dice desde el 12: antes no tiene caso abrirlo por ellos. */
    private fun DownloadEntity.formatUnknown(row: QualityRow): Boolean {
        val missesDetail = isLossless() && (bitDepth == null || sampleRateHz == null)
        return row.toSong().level == QualityLevel.UNKNOWN || (missesDetail && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
    }

    private fun DownloadEntity.isLossless() = AudioCodec.fromMimeType(mimeType).isLossless

    private suspend fun read(row: QualityRow, file: DownloadEntity, path: String) {
        val read = tags.readFile(path, file.mimeType)
        val durationMs = row.track.durationMs.takeIf { it > 0 } ?: read.durationMs
        downloads.markDone(
            TrackId(file.trackId),
            DownloadedFile(
                path = path,
                mimeType = file.mimeType ?: read.mimeType,
                sizeBytes = file.downloadedBytes,
                bitrateKbps = file.bitrateKbps ?: read.bitrateKbps
                    ?: QualityClassifier.estimateBitrateKbps(file.downloadedBytes, durationMs),
                sampleRateHz = file.sampleRateHz ?: read.sampleRateHz,
                bitDepth = file.bitDepth ?: read.bitDepth,
            ),
        )
        if (row.track.durationMs <= 0 && durationMs > 0) dao.saveDuration(file.trackId, durationMs)
    }
}

/** Lo que dice de sí mismo un archivo descargado. */
internal fun AudioTagReader.readFile(path: String, mimeType: String?): AudioTags = File(path).let {
    read(AudioDocument(it.toUri().toString(), it.name, mimeType, it.length(), modifiedMs = 0, folder = null))
}
