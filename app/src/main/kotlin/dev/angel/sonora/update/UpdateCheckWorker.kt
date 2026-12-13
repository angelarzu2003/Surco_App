package dev.angel.sonora.update

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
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
import dev.angel.sonora.MainActivity
import dev.angel.sonora.R
import java.util.concurrent.TimeUnit

/**
 * Una vez al día (con red): si hay una versión nueva, notificación "Sonora X disponible". Se avisa una sola vez por
 * versión; tocarla abre la app y empieza a actualizar.
 */
@HiltWorker
class UpdateCheckWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val updates: GitHubUpdateNotice,
    private val models: IaModelManager,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        // La IA se pone al día junto con la revisión de versiones de la app, en paralelo (solo los modelos que ya tiene).
        models.autoUpdate()
        val update = updates.newer() ?: return Result.success()
        val prefs = applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getString(KEY_NOTIFIED, null) == update.version) return Result.success()
        notify(update.version)
        prefs.edit { putString(KEY_NOTIFIED, update.version) }
        return Result.success()
    }

    @SuppressLint("MissingPermission") // Sin permiso de notificaciones Android no la muestra; el aviso sigue en la app.
    private fun notify(version: String) {
        val context = applicationContext
        val manager = NotificationManagerCompat.from(context)
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(context.getString(R.string.update_channel))
                .build(),
        )
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_UPDATE)
                .putExtra(UpdateIntentToken.EXTRA, UpdateIntentToken.issue(context))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(context.getString(R.string.update_notification_title, version))
            .setContentText(context.getString(R.string.update_notification_text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    companion object {
        /** Tras actualizarse, por si Android no deja volver a abrir la app sola: tocarla la abre. */
        @SuppressLint("MissingPermission")
        fun notifyUpdated(context: Context) {
            val manager = NotificationManagerCompat.from(context)
            // Canal propio de importancia alta: el aviso aparece arriba de la pantalla, no solo en la barra.
            manager.createNotificationChannel(
                NotificationChannelCompat.Builder(UPDATED_CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_HIGH)
                    .setName(context.getString(dev.angel.sonora.core.ui.R.string.update_done_title))
                    .build(),
            )
            val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
            val open = PendingIntent.getActivity(context, 1, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val notification = NotificationCompat.Builder(context, UPDATED_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentTitle(context.getString(dev.angel.sonora.core.ui.R.string.update_done_title))
                .setContentText(context.getString(dev.angel.sonora.core.ui.R.string.update_done_text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            runCatching { manager.notify(UPDATED_NOTIFICATION_ID, notification) }
        }

        /** Al abrir la app ya no hace falta el aviso de "se actualizó". */
        fun clearUpdated(context: Context) = NotificationManagerCompat.from(context).cancel(UPDATED_NOTIFICATION_ID)

        private const val UPDATED_NOTIFICATION_ID = 3_004
        private const val UPDATED_CHANNEL_ID = "update_done"

        /** La notificación abre la app con esta acción: MainActivity empieza a actualizar. */
        const val ACTION_UPDATE = "dev.angel.sonora.action.UPDATE"
        private const val WORK_NAME = "update-check"
        private const val CHANNEL_ID = "updates"
        private const val NOTIFICATION_ID = 3_003
        private const val PREFS = "updates"
        private const val KEY_NOTIFIED = "notified_version"
        private const val EVERY_HOURS = 24L

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(EVERY_HOURS, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
