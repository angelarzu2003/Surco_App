package dev.angel.sonora.core.data.quality

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.annotation.StringRes
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dev.angel.sonora.core.data.R
import dev.angel.sonora.core.domain.streaming.QualityImprover

/**
 * El trabajo de fondo de "Mejorar calidad": con mucha música la búsqueda tarda más de una hora, así que sigue aunque se
 * salga de la app, con su progreso a la vista, y avisa al terminar. Si se corta (sin Wi-Fi, páginas que no contestan)
 * sigue más tarde donde iba.
 */
@HiltWorker
class QualityReviewWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val analysis: QualityAnalysis,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        promote(null)
        if (!analysis.run(::promote)) return Result.retry()
        announce(analysis.improvable())
        return Result.success()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo(null)

    private suspend fun promote(progress: QualityProgress?) {
        try {
            setForeground(foregroundInfo(progress))
        } catch (
            // En un reintento, Android 12 o más nuevo no deja mostrar el aviso desde el fondo: el trabajo sigue sin él.
            @Suppress("SwallowedException") e: IllegalStateException,
        ) {
            return
        }
    }

    private fun foregroundInfo(progress: QualityProgress?): ForegroundInfo {
        val text = progress?.let {
            applicationContext.getString(R.string.notification_song_progress, it.done, it.total, it.current.title)
        }
        channel(PROGRESS_CHANNEL, R.string.quality_channel, NotificationManagerCompat.IMPORTANCE_LOW)
        val notification = NotificationCompat.Builder(applicationContext, PROGRESS_CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(applicationContext.getString(R.string.quality_notification_title))
            .setContentText(text)
            .setContentIntent(openScreen())
            .setProgress(progress?.total ?: 0, progress?.done ?: 0, progress == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(PROGRESS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(PROGRESS_ID, notification)
        }
    }

    @SuppressLint("MissingPermission") // Sin permiso de notificaciones Android no la muestra; el resultado está en la pantalla.
    private fun announce(better: Int) {
        val context = applicationContext
        val title = if (better == 0) {
            context.getString(R.string.quality_nothing_title)
        } else {
            context.resources.getQuantityString(R.plurals.quality_found_title, better, better)
        }
        channel(RESULT_CHANNEL, R.string.quality_result_channel, NotificationManagerCompat.IMPORTANCE_DEFAULT)
        val notification = NotificationCompat.Builder(context, RESULT_CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(context.getString(if (better == 0) R.string.quality_nothing_text else R.string.quality_found_text))
            .setContentIntent(openScreen())
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(RESULT_ID, notification) }
    }

    private fun openScreen(): PendingIntent = PendingIntent.getActivity(
        applicationContext,
        0,
        Intent(Intent.ACTION_VIEW, QualityImprover.LINK.toUri())
            .setPackage(applicationContext.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun channel(id: String, @StringRes name: Int, importance: Int) {
        val channel = NotificationChannelCompat.Builder(id, importance).setName(applicationContext.getString(name)).build()
        NotificationManagerCompat.from(applicationContext).createNotificationChannel(channel)
    }

    private companion object {
        const val PROGRESS_CHANNEL = "improve_quality"
        const val RESULT_CHANNEL = "improve_quality_result"
        const val PROGRESS_ID = 4_202
        const val RESULT_ID = 4_203
    }
}
