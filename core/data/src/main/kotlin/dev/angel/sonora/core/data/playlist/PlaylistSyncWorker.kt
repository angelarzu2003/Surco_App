package dev.angel.sonora.core.data.playlist

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.repository.PlaylistLinkImporter
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/**
 * Una vez por semana, con red y batería, vuelve a leer las listas importadas de YouTube Music y Spotify y les agrega
 * las canciones nuevas ([PlaylistLinkImporter.refreshAll]). Sin listas importadas no hace nada.
 */
@HiltWorker
class PlaylistSyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val importer: PlaylistLinkImporter,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        importer.refreshAll()
        return Result.success()
    }
}

/** Programa [PlaylistSyncWorker] (una sola vez aunque se llame en cada arranque). */
class PlaylistSync @Inject constructor(@ApplicationContext private val context: Context) {
    fun schedule() {
        val request = PeriodicWorkRequestBuilder<PlaylistSyncWorker>(DAYS_BETWEEN_SYNCS, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    private companion object {
        const val WORK_NAME = "sync-imported-playlists"
        const val DAYS_BETWEEN_SYNCS = 7L
    }
}
