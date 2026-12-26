package dev.angel.sonora.core.data.quality

import androidx.core.net.toUri
import dev.angel.sonora.core.data.library.AudioDocument
import dev.angel.sonora.core.data.library.AudioTagReader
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
        dao.songs().forEach { row ->
            val file = row.download ?: return@forEach
            val path = file.path ?: return@forEach
            if (file.formatUnknown(row) && !path.endsWith(ENCRYPTED) && seen.add(path)) {
                nullOnFault(ErrorCode.LIBRARY_TAGS) { read(row, file, path) }
            }
        }
    }

    private fun DownloadEntity.formatUnknown(row: QualityRow): Boolean = state == DownloadEntity.DONE &&
        (row.toSong().level == QualityLevel.UNKNOWN || (isLossless() && bitDepth == null && sampleRateHz == null))

    private fun DownloadEntity.isLossless() = AudioCodec.fromMimeType(mimeType).isLossless

    private suspend fun read(row: QualityRow, file: DownloadEntity, path: String) {
        val uri = File(path).toUri().toString()
        val read = tags.read(AudioDocument(uri, File(path).name, file.mimeType, file.downloadedBytes, modifiedMs = 0, folder = null))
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

    private companion object {
        /** Las descargas cifradas: solo las abre el reproductor, y al bajarlas se guardó su formato. */
        const val ENCRYPTED = ".senc"
    }
}
