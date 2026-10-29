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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Singleton
class RoomDownloadStore @Inject constructor(private val dao: StreamingDao, @IoDispatcher private val io: CoroutineDispatcher) :
    DownloadStore {

    override fun observeAll(): Flow<List<Download>> = dao.observeDownloads().map { rows -> rows.map { it.toDomain() } }

    override fun observe(id: TrackId): Flow<Download?> = dao.observeDownload(id.value).map { it?.toDomain() }

    override suspend fun get(id: TrackId): Download? = withContext(io) { dao.getDownload(id.value)?.toDomain() }

    override suspend fun file(id: TrackId): DownloadedFile? = withContext(io) {
        val row = dao.getDownload(id.value)?.download ?: return@withContext null
        val path = row.path
        if (row.state != DownloadEntity.DONE || path == null) return@withContext null
        DownloadedFile(path, row.mimeType, row.downloadedBytes, row.bitrateKbps, row.sampleRateHz, row.bitDepth)
    }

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

    override suspend fun updateProgress(id: TrackId, downloadedBytes: Long) = withContext(io) {
        dao.updateProgress(id.value, downloadedBytes)
    }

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

    override suspend fun markFailed(id: TrackId, error: String?) = withContext(io) { dao.markFailed(id.value, error) }

    override suspend fun delete(id: TrackId) = withContext(io) { dao.deleteDownload(id.value) }

    private suspend fun update(id: TrackId, transform: (DownloadEntity) -> DownloadEntity) = withContext(io) {
        dao.getDownload(id.value)?.download?.let { dao.upsertDownload(transform(it)) }
        Unit
    }
}

private fun DownloadWithTrack.toDomain() = Download(
    // La pantalla de descargas no muestra "Me gusta"; se evita otra consulta por fila.
    track = track.toDomain(liked = false, downloaded = download.state == DownloadEntity.DONE),
    state = DownloadState.entries.firstOrNull { it.name == download.state } ?: DownloadState.FAILED,
    downloadedBytes = download.downloadedBytes,
    totalBytes = download.totalBytes,
    provider = download.provider?.let(ProviderId::fromKey),
    createdAtMs = download.createdAt,
    error = download.error,
)
