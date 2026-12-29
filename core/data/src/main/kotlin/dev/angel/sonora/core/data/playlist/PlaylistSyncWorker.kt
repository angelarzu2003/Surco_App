package dev.angel.sonora.core.data.playlist

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.nullOnFault
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.repository.PlaylistLinkImporter
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/**
 * Una vez por semana, con red y batería, vuelve a leer las listas importadas de YouTube Music y Spotify y les agrega
 * las canciones nuevas ([PlaylistLinkImporter.refreshAll]). Sin listas importadas no hace nada. Con una [PLAYLIST] termina solo
 * esa, que se quedó a medias porque YouTube dejó de contestar.
 */
@HiltWorker
class PlaylistSyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val importer: PlaylistLinkImporter,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val unfinished = inputData.getLong(PLAYLIST, NONE)
        if (unfinished == NONE) {
            importer.refreshAll()
            return Result.success()
        }
        val finished = nullOnFault(ErrorCode.PLAYLIST_REFRESH) { importer.finish(PlaylistId(unfinished)) } == true
        // Si no contesta en todo el día, queda para la de cada semana.
        return if (finished || runAttemptCount >= MAX_TRIES) Result.success() else Result.retry()
    }

    internal companion object {
        const val PLAYLIST = "playlist"
        private const val NONE = -1L
        private const val MAX_TRIES = 6
    }
}

/** Programa [PlaylistSyncWorker]: cada semana (una sola vez aunque se llame en cada arranque) y al rato para la que quedó a medias. */
class PlaylistSync @Inject constructor(@ApplicationContext private val context: Context) : UnfinishedPlaylists {
    /** El bloqueo de YouTube se quita solo entre los 15 y los 20 minutos (medido el 28/12/2026). */
    override fun finishLater(id: PlaylistId) {
        val request = OneTimeWorkRequestBuilder<PlaylistSyncWorker>()
            .setInputData(workDataOf(PlaylistSyncWorker.PLAYLIST to id.value))
            .setInitialDelay(REST_MINUTES, TimeUnit.MINUTES)
            .setBackoffCriteria(BackoffPolicy.LINEAR, REST_MINUTES, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("$FINISH_NAME${id.value}", ExistingWorkPolicy.REPLACE, request)
    }

    fun schedule() {
        val request = PeriodicWorkRequestBuilder<PlaylistSyncWorker>(DAYS_BETWEEN_SYNCS, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    private companion object {
        const val WORK_NAME = "sync-imported-playlists"
        const val FINISH_NAME = "finish-imported-playlist-"
        const val DAYS_BETWEEN_SYNCS = 7L
        const val REST_MINUTES = 25L
    }
}
