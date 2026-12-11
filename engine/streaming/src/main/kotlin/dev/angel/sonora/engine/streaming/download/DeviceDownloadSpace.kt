package dev.angel.sonora.engine.streaming.download

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.model.Download
import dev.angel.sonora.core.domain.model.DownloadState
import dev.angel.sonora.core.domain.model.DownloadStorage
import dev.angel.sonora.core.domain.repository.DownloadStore
import dev.angel.sonora.core.domain.streaming.DownloadSpace
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

/** El espacio libre se lee del sistema de archivos donde irá la próxima descarga (privado o `Sonora/Descargas`). */
class DeviceDownloadSpace @Inject constructor(
    private val store: DownloadStore,
    private val settings: CurrentSettings,
    private val files: DownloadFiles,
    private val config: StreamingConfig,
) : DownloadSpace {

    override suspend fun storage(): DownloadStorage = storageOf(store.observeAll().first(), settings.get().downloadLimitMb, files.current())

    override fun observe(): Flow<DownloadStorage> =
        combine(store.observeAll(), settings.flow) { downloads, current -> storageOf(downloads, current.downloadLimitMb, files.current()) }

    private fun storageOf(downloads: List<Download>, limitMb: Int, directory: File) = DownloadStorage(
        usedBytes = downloads.filter { it.state == DownloadState.DONE }.sumOf { it.downloadedBytes },
        limitBytes = DownloadStorage.limitOf(limitMb),
        freeBytes = files.freeBytes(directory),
        reserveBytes = config.downloadReserveBytes,
    )
}
