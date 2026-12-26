package dev.angel.sonora.core.data.library

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.data.R
import dev.angel.sonora.core.domain.repository.ArtworkFixState
import dev.angel.sonora.core.domain.repository.ArtworkFixer
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/**
 * "Buscar carátulas de todas las canciones" como trabajo de Android: con 500 canciones tarda varios minutos y, si solo
 * corriera mientras la app está abierta, Android (sobre todo en Vivo, Xiaomi, Oppo…) lo corta al salir o apagar la
 * pantalla. Corre como servicio en primer plano con su notificación de progreso; si aun así lo detienen o se cae la
 * red, se reintenta y sigue donde iba (lo ya revisado queda guardado).
 */
@HiltWorker
class ArtworkWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val fixer: ArtworkFixer,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        promote(0, 0)
        val since = inputData.getLong(KEY_SINCE, 0)
        // Cada canción actualiza la notificación con su nombre ("12 de 300 · Caravan Palace · Aftermath").
        val finished = fixer.runAll(since) { done, total ->
            promote(done, total, (fixer.state.value as? ArtworkFixState.Running)?.current.orEmpty())
        }
        return if (finished) Result.success() else Result.retry()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo(0, 0)

    private suspend fun promote(done: Int, total: Int, current: String = "") {
        try {
            setForeground(foregroundInfo(done, total, current))
        } catch (
            // Android 12+ no deja abrir un servicio en primer plano desde segundo plano (p. ej. en un reintento):
            // el trabajo sigue igual, solo que sin notificación.
            @Suppress("SwallowedException") e: IllegalStateException,
        ) {
            return
        }
    }

    private fun foregroundInfo(done: Int, total: Int, current: String = ""): ForegroundInfo {
        val context = applicationContext
        NotificationManagerCompat.from(context).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(context.getString(R.string.artwork_channel))
                .build(),
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(context.getString(R.string.artwork_notification_title))
            .setContentText(
                when {
                    total == 0 -> null
                    current.isBlank() -> context.getString(R.string.artwork_notification_progress, done, total)
                    else -> context.getString(R.string.notification_song_progress, done, total, current)
                },
            )
            .setProgress(total, done, total == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    internal companion object {
        const val KEY_SINCE = "since"
        private const val CHANNEL_ID = "artwork"
        private const val NOTIFICATION_ID = 4_201
    }
}

/**
 * Encola el trabajo una sola vez; espera a que haya red y reintenta con pausas crecientes. Pedirlo de nuevo reemplaza
 * al anterior: si estaba esperando un reintento (que puede tardar horas) arranca ya, y sigue donde iba.
 */
class WorkManagerArtworkScheduler @Inject constructor(@ApplicationContext private val context: Context) : ArtworkScheduler {
    override fun schedule(since: Long) {
        val request = OneTimeWorkRequestBuilder<ArtworkWorker>()
            .setInputData(workDataOf(ArtworkWorker.KEY_SINCE to since))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, RETRY_MINUTES, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
    }

    private companion object {
        const val WORK_NAME = "find-artwork"
        const val RETRY_MINUTES = 1L
    }
}
