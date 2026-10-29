package dev.angel.sonora.engine.streaming.download

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.repository.DownloadStore
import dev.angel.sonora.core.domain.streaming.Downloader
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import java.util.concurrent.TimeUnit
import javax.inject.Inject

class WorkManagerDownloader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: DownloadStore,
    private val settings: CurrentSettings,
    private val files: DownloadFiles,
) : Downloader {

    private val workManager get() = WorkManager.getInstance(context)

    override suspend fun enqueue(tracks: List<Track>, preferred: StreamCandidate?) {
        // Los archivos locales ya están en el teléfono.
        val remote = tracks.filter { it.isRemote }.distinctBy { it.id }
        if (remote.isEmpty()) return
        // Elegir otro formato reemplaza la descarga anterior (y su archivo) en vez de quedarse con la vieja.
        if (preferred != null) {
            remote.forEach { track ->
                files.deleteIfOwned(store.file(track.id)?.path)
                store.delete(track.id)
            }
        }
        store.markQueued(remote.map { it.id })
        val network = if (settings.get().downloadOnWifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        remote.forEach { track ->
            val request = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setInputData(
                    workDataOf(
                        DownloadWorker.KEY_TRACK_ID to track.id.value,
                        DownloadWorker.KEY_PREFERRED_MIME to preferred?.mimeType,
                        DownloadWorker.KEY_PREFERRED_KBPS to (preferred?.bitrateKbps ?: 0),
                        DownloadWorker.KEY_PREFERRED_BITS to (preferred?.bitDepth ?: 0),
                    ),
                )
                .setConstraints(Constraints.Builder().setRequiredNetworkType(network).setRequiresStorageNotLow(true).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
                .addTag(TAG)
                .build()
            // Con un formato elegido se reemplaza lo que hubiera en cola para esa canción.
            val policy = if (preferred != null) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
            workManager.enqueueUniqueWork(workName(track), policy, request)
        }
    }

    override suspend fun remove(track: Track) {
        workManager.cancelUniqueWork(workName(track))
        files.deleteIfOwned(store.file(track.id)?.path)
        store.delete(track.id)
    }

    private fun workName(track: Track) = "download-${track.id.value}"

    private companion object {
        const val TAG = "sonora-download"
        const val BACKOFF_SECONDS = 30L
    }
}
