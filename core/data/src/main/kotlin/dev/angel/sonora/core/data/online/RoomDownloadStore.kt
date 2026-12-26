package dev.angel.sonora.core.data.online

import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.data.mapper.toDomain
import dev.angel.sonora.core.database.dao.StreamingDao
import dev.angel.sonora.core.database.entity.DownloadEntity
import dev.angel.sonora.core.database.entity.DownloadWithTrack
import dev.angel.sonora.core.domain.model.Download
import dev.angel.sonora.core.domain.model.DownloadState
import dev.angel.sonora.core.domain.model.DownloadedFile
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.repository.DownloadStore
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

@Singleton
class RoomDownloadStore @Inject constructor(private val dao: StreamingDao, @IoDispatcher private val io: CoroutineDispatcher) :
    DownloadStore {

    /**
     * Cuánto va de cada descarga, solo en memoria. Antes se guardaba en la tabla cada 512 KB y, como las listas de la
     * biblioteca también la miran (para saber qué está descargado), se volvían a leer enteras varias veces por segundo.
     */
    private val progress = MutableStateFlow<Map<Long, Long>>(emptyMap())

    override fun observeAll(): Flow<List<Download>> = combine(dao.observeDownloads(), progress) { rows, live ->
        rows.map { it.toDomain(live) }
    }

    override fun observe(id: TrackId): Flow<Download?> =
        combine(dao.observeDownload(id.value), progress) { row, live -> row?.toDomain(live) }.distinctUntilChanged()

    override suspend fun get(id: TrackId): Download? = withContext(io) { dao.getDownload(id.value)?.toDomain(progress.value) }

    override suspend fun file(id: TrackId): DownloadedFile? = withContext(io) { dao.getDownload(id.value)?.download?.file }

    override suspend fun markQueued(ids: List<TrackId>) = withContext(io) {
        val now = System.currentTimeMillis()
        ids.forEach { id ->
            val previous = dao.getDownload(id.value)?.download
            // Una descarga terminada no se vuelve a encolar.
            if (previous?.state == DownloadEntity.DONE) return@forEach
            dao.upsertDownload(
                DownloadEntity(
                    trackId = id.value,
                    state = DownloadState.QUEUED.name,
                    path = null,
                    downloadedBytes = 0,
                    totalBytes = null,
                    mimeType = null,
                    bitrateKbps = null,
                    sampleRateHz = null,
                    bitDepth = null,
                    provider = null,
                    error = null,
                    createdAt = previous?.createdAt ?: now,
                ),
            )
        }
    }

    override suspend fun markRunning(id: TrackId, provider: ProviderId, totalBytes: Long?) = update(id) {
        it.copy(state = DownloadState.RUNNING.name, provider = provider.key, totalBytes = totalBytes, downloadedBytes = 0, error = null)
    }

    override suspend fun updateProgress(id: TrackId, downloadedBytes: Long) = progress.update { it + (id.value to downloadedBytes) }

    override suspend fun markDone(id: TrackId, file: DownloadedFile) = update(id) {
        it.copy(
            state = DownloadState.DONE.name,
            path = file.path,
            downloadedBytes = file.sizeBytes,
            totalBytes = file.sizeBytes,
            mimeType = file.mimeType,
            bitrateKbps = file.bitrateKbps,
            sampleRateHz = file.sampleRateHz,
            bitDepth = file.bitDepth,
            error = null,
        )
    }

    override suspend fun markFailed(id: TrackId, error: String?) = withContext(io) {
        dao.markFailed(id.value, error)
        forgetProgress(id)
    }

    override suspend fun delete(id: TrackId) = withContext(io) {
        dao.deleteDownload(id.value)
        forgetProgress(id)
    }

    private fun forgetProgress(id: TrackId) = progress.update { it - id.value }

    private suspend fun update(id: TrackId, transform: (DownloadEntity) -> DownloadEntity) = withContext(io) {
        dao.getDownload(id.value)?.download?.let { dao.upsertDownload(transform(it)) }
        forgetProgress(id)
    }
}

/** null si la descarga no está completa. */
private val DownloadEntity.file: DownloadedFile?
    get() = path?.takeIf { state == DownloadEntity.DONE }
        ?.let { DownloadedFile(it, mimeType, downloadedBytes, bitrateKbps, sampleRateHz, bitDepth) }

private fun DownloadWithTrack.toDomain(progress: Map<Long, Long>) = Download(
    // La pantalla de descargas no muestra "Me gusta"; se evita otra consulta por fila.
    track = track.toDomain(liked = false, downloaded = download.state == DownloadEntity.DONE),
    state = DownloadState.entries.firstOrNull { it.name == download.state } ?: DownloadState.FAILED,
    downloadedBytes = progress[download.trackId]?.takeIf { download.state == DownloadState.RUNNING.name } ?: download.downloadedBytes,
    totalBytes = download.totalBytes,
    provider = download.provider?.let(ProviderId::fromKey),
    createdAtMs = download.createdAt,
    error = download.error,
    file = download.file,
)
