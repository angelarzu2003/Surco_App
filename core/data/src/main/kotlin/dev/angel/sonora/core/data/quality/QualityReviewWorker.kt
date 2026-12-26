package dev.angel.sonora.core.data.quality

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * El trabajo de fondo de "Mejorar calidad" en Android 13 o anterior (desde el 14 es [QualityReviewJob]): con mucha música la
 * búsqueda tarda cerca de una hora, así que sigue aunque se salga de la app, con su progreso a la vista, y avisa al
 * terminar. Si se corta (sin Wi-Fi, páginas que no contestan) sigue más tarde donde iba.
 */
@HiltWorker
class QualityReviewWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val analysis: QualityAnalysis,
    private val notices: QualityNotices,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        promote(null)
        if (!analysis.run(::promote)) return Result.retry()
        notices.announce(analysis.improvable())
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
        val notification = notices.progress(progress)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(QualityNotices.PROGRESS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(QualityNotices.PROGRESS_ID, notification)
        }
    }
}
