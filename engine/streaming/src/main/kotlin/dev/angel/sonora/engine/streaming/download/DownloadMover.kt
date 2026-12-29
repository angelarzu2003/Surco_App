package dev.angel.sonora.engine.streaming.download

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.model.DownloadState
import dev.angel.sonora.core.domain.repository.DownloadStore
import dev.angel.sonora.core.domain.repository.ProblemLog
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.domain.repository.UserDataFolder
import dev.angel.sonora.engine.streaming.di.StreamingScope
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Lo ya descargado (memoria privada y subcarpetas de antes) pasa a `Surco/`, al abrir la app o al encender la opción. */
@Singleton
class DownloadMover @Inject constructor(
    private val settings: SettingsRepository,
    private val store: DownloadStore,
    private val folder: UserDataFolder,
    private val files: DownloadFiles,
    private val config: StreamingConfig,
    private val problems: ProblemLog,
    @StreamingScope private val scope: CoroutineScope,
) {
    private var job: Job? = null

    fun start() {
        if (job != null) return
        job = scope.launch {
            // También con la opción apagada: lo que ya estaba en la carpeta se queda ahí, pero con el nombre de hoy.
            settings.settings.map { it.downloadsShared }.distinctUntilChanged().keepTrying().collect { moveAll() }
        }
    }

    internal suspend fun moveAll() = withContext(Dispatchers.IO) {
        folder.gatherDownloads()
        val target = folder.downloadsDirectory() ?: return@withContext
        store.observeAll().first().filter { it.state == DownloadState.DONE }.forEach { download ->
            val file = store.file(download.track.id) ?: return@forEach
            try {
                val moved = files.copyToShared(file.path, target, config.downloadReserveBytes) ?: return@forEach
                // Mientras se copiaba pudo quitarse o cambiarse de formato: entonces la copia sobra.
                if (store.file(download.track.id)?.path == file.path) {
                    store.markDone(download.track.id, file.copy(path = moved.absolutePath))
                    files.deleteIfOwned(file.path)
                } else {
                    moved.delete()
                }
            } catch (
                // Sin espacio o la carpeta no deja escribir: la canción se queda donde está y sigue sonando.
                e: IOException,
            ) {
                problems.record(ErrorCode.DOWNLOAD_MOVE, e)
            }
        }
    }
}
