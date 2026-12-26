package dev.angel.sonora.core.data.quality

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.annotation.StringRes
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.data.R
import dev.angel.sonora.core.domain.streaming.QualityImprover
import javax.inject.Inject

/** Los avisos de "Mejorar calidad": por dónde va la búsqueda y, al terminar, cuántas encontró. */
class QualityNotices @Inject constructor(@ApplicationContext private val context: Context) {

    /** null: todavía no se sabe cuántas son. */
    fun progress(progress: QualityProgress?): Notification {
        val text = progress?.let { context.getString(R.string.notification_song_progress, it.done, it.total, it.current.title) }
        channel(PROGRESS_CHANNEL, R.string.quality_channel, NotificationManagerCompat.IMPORTANCE_LOW)
        return NotificationCompat.Builder(context, PROGRESS_CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(context.getString(R.string.quality_notification_title))
            .setContentText(text)
            .setContentIntent(openScreen())
            .setProgress(progress?.total ?: 0, progress?.done ?: 0, progress == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
    }

    @SuppressLint("MissingPermission") // Sin permiso de notificaciones Android no la muestra; el resultado está en la pantalla.
    fun announce(better: Int) {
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
        context,
        0,
        Intent(Intent.ACTION_VIEW, QualityImprover.LINK.toUri())
            .setPackage(context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun channel(id: String, @StringRes name: Int, importance: Int) {
        val channel = NotificationChannelCompat.Builder(id, importance).setName(context.getString(name)).build()
        NotificationManagerCompat.from(context).createNotificationChannel(channel)
    }

    companion object {
        const val PROGRESS_ID = 4_202
        private const val RESULT_ID = 4_203
        private const val PROGRESS_CHANNEL = "improve_quality"
        private const val RESULT_CHANNEL = "improve_quality_result"
    }
}
