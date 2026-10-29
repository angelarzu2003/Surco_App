package dev.angel.sonora.engine.streaming.download

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.model.Download
import dev.angel.sonora.core.domain.model.DownloadState
import dev.angel.sonora.core.domain.model.DownloadStorage
import dev.angel.sonora.core.domain.repository.DownloadStore
import dev.angel.sonora.core.domain.streaming.DownloadSpace
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

/** El espacio libre se lee del sistema de archivos donde viven las descargas (almacenamiento privado de la app). */
class DeviceDownloadSpace @Inject constructor(
    private val store: DownloadStore,
    private val settings: CurrentSettings,
    private val files: DownloadFiles,
    private val config: StreamingConfig,
) : DownloadSpace {

    override suspend fun storage(): DownloadStorage = storageOf(store.observeAll().first(), settings.get().downloadLimitMb)

    override fun observe(): Flow<DownloadStorage> =
        combine(store.observeAll(), settings.flow) { downloads, current -> storageOf(downloads, current.downloadLimitMb) }

    private fun storageOf(downloads: List<Download>, limitMb: Int) = DownloadStorage(
        usedBytes = downloads.filter { it.state == DownloadState.DONE }.sumOf { it.downloadedBytes },
        limitBytes = DownloadStorage.limitOf(limitMb),
        freeBytes = files.directory.usableSpace,
        reserveBytes = config.downloadReserveBytes,
    )
}
