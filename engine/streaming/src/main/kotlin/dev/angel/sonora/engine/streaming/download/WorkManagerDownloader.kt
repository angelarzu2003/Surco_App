package dev.angel.sonora.engine.streaming.download

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.model.DownloadState
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.repository.DownloadStore
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.domain.streaming.DownloadActivity
import dev.angel.sonora.core.domain.streaming.Downloader
import dev.angel.sonora.core.domain.streaming.FormatRequest
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

class WorkManagerDownloader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: DownloadStore,
    private val settings: CurrentSettings,
    private val savedSettings: SettingsRepository,
    private val files: DownloadFiles,
    formatChanges: FormatChanges,
) : Downloader {

    override val formatFailures: Flow<String> = formatChanges.failures

    private val workManager get() = WorkManager.getInstance(context)

    override val activity: Flow<DownloadActivity>
        get() = workManager.getWorkInfosByTagFlow(TAG).map(::downloadActivity).distinctUntilChanged()

    override val formatRequests: Flow<List<FormatRequest>>
        get() = workManager.getWorkInfosByTagFlow(TAG).map(::formatRequests).distinctUntilChanged()

    override suspend fun enqueue(tracks: List<Track>, preferred: StreamCandidate?) = enqueue(tracks, preferred, automatic = false)

    override suspend fun enqueueAutomatic(tracks: List<Track>) = enqueue(tracks, preferred = null, automatic = true)

    private suspend fun enqueue(tracks: List<Track>, preferred: StreamCandidate?, automatic: Boolean) {
        // Los archivos locales ya están en el teléfono.
        val remote = tracks.filter { it.isRemote }.distinctBy { it.id }
        if (remote.isEmpty()) return
        if (!automatic) savedSettings.updateStreaming { it.keepingAgain(remote.ids()) }
        // Con otro formato, la descarga anterior sigue lista hasta que la nueva esté completa (ver DownloadWorker): antes
        // se borraba primero y, si la nueva fallaba, la canción se quedaba sin archivo.
        store.markQueued(remote.map { it.id })
        val current = settings.get()
        val waiting = if (automatic) emptySet() else waitingAutomatic()
        remote.forEach { track ->
            // Con un formato elegido se reemplaza lo que hubiera en cola para esa canción; también lo automático que
            // esperaba al cargador: lo que pides tú baja enseguida.
            val replace = preferred != null || track.id.value in waiting
            val policy = if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
            val order = DownloadOrder.of(track.id.value, automatic, preferred)
            workManager.enqueueUniqueWork(workName(track), policy, request(order, current).build())
        }
    }

    /** Las automáticas que todavía no empiezan. */
    private suspend fun waitingAutomatic(): Set<Long> = workManager.getWorkInfosByTagFlow(TAG).first()
        .filter { it.state == WorkInfo.State.ENQUEUED }
        .mapNotNull { DownloadOrder.fromTags(it.tags) }
        .filter { it.automatic }
        .mapTo(HashSet()) { it.trackId }

    override suspend fun applyRules() {
        val current = settings.get()
        workManager.getWorkInfosByTagFlow(TAG).first().filter { !it.state.isFinished }.forEach { info ->
            val order = DownloadOrder.fromTags(info.tags) ?: return@forEach
            // El mismo trabajo con otras condiciones: no pierde su lugar ni corta lo que ya está bajando.
            if (info.constraints != constraints(order, current)) workManager.updateWork(request(order, current).setId(info.id).build())
        }
    }

    override suspend fun repair() {
        val pending = store.observeAll().first().filter { it.state == DownloadState.QUEUED || it.state == DownloadState.RUNNING }
        pending.forEach { download ->
            val works = workManager.getWorkInfosForUniqueWorkFlow(workName(download.track)).first()
            if (works.all { it.state.isFinished }) store.markFailed(download.track.id, INTERRUPTED)
        }
    }

    private fun constraints(order: DownloadOrder, current: StreamingSettings): Constraints = Constraints.Builder()
        .setRequiredNetworkType(if (current.downloadOnWifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
        .setRequiresStorageNotLow(true)
        // Lo que pides tú baja enseguida; lo automático puede esperar al cargador.
        .setRequiresCharging(order.automatic && current.keepWhileCharging)
        .build()

    private fun request(order: DownloadOrder, current: StreamingSettings) = OneTimeWorkRequestBuilder<DownloadWorker>()
        .setInputData(
            workDataOf(
                DownloadWorker.KEY_TRACK_ID to order.trackId,
                DownloadWorker.KEY_PREFERRED_MIME to order.mime,
                DownloadWorker.KEY_PREFERRED_KBPS to order.kbps,
                DownloadWorker.KEY_PREFERRED_BITS to order.bits,
            ),
        )
        .setConstraints(constraints(order, current))
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
        .addTag(TAG)
        .apply { order.tags().forEach(::addTag) }

    override suspend fun remove(track: Track) = remove(listOf(track))

    override suspend fun remove(tracks: List<Track>) {
        // Antes de borrar: "Sin conexión" ve que falta un archivo y lo pediría de nuevo a los pocos segundos.
        savedSettings.updateStreaming { it.notKeeping(tracks.ids()) }
        tracks.forEach { removeFile(it) }
    }

    private suspend fun removeFile(track: Track) {
        workManager.cancelUniqueWork(workName(track))
        files.deleteIfOwned(store.file(track.id)?.path)
        store.delete(track.id)
    }

    private fun List<Track>.ids() = mapTo(HashSet()) { it.id.value }

    private fun workName(track: Track) = "download-${track.id.value}"

    private companion object {
        const val TAG = "sonora-download"
        const val BACKOFF_SECONDS = 30L
        const val INTERRUPTED = "Se interrumpió"
    }
}

/** Una condición solo cuenta si la piden todas las que esperan: si alguna puede empezar sin cargador, no es eso lo que falta. */
internal fun downloadActivity(works: List<WorkInfo>): DownloadActivity {
    val waiting = works.filter { !it.state.isFinished }.map { it.constraints }
    return DownloadActivity(
        running = works.any { it.state == WorkInfo.State.RUNNING },
        needsWifi = waiting.isNotEmpty() && waiting.all { it.requiredNetworkType == NetworkType.UNMETERED },
        needsCharger = waiting.isNotEmpty() && waiting.all { it.requiresCharging() },
    )
}

/** Los que ya bajaron no salen: su formato está en la lista de descargas. */
internal fun formatRequests(works: List<WorkInfo>): List<FormatRequest> = works
    .filter { it.state != WorkInfo.State.SUCCEEDED && it.state != WorkInfo.State.CANCELLED }
    .mapNotNull { work ->
        val order = DownloadOrder.fromTags(work.tags) ?: return@mapNotNull null
        val mime = order.mime ?: return@mapNotNull null
        FormatRequest(
            trackId = TrackId(order.trackId),
            mimeType = mime,
            bitrateKbps = order.kbps.takeIf { it > 0 },
            bitDepth = order.bits.takeIf { it > 0 },
            running = work.state == WorkInfo.State.RUNNING,
            failed = work.state == WorkInfo.State.FAILED,
        )
    }
