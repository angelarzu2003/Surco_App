package dev.angel.sonora.health

import android.app.Activity
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.Window
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.feature.report.ReportTrail

/**
 * Mide cada cuadro con lo que ya calcula Android (FrameMetrics), en un hilo aparte: no hace más lenta la pantalla. Un
 * tirón de [SessionTally.STALL_MS] o más se anota con la pantalla en la que pasó.
 */
class FrameWatch(private val tally: SessionTally) {

    private val handler by lazy { Handler(HandlerThread("cuadros").apply { start() }.looper) }
    private val watching = HashMap<Activity, Window.OnFrameMetricsAvailableListener>()

    fun attach(activity: Activity) {
        val budgetMs = budgetOf(activity)
        val openedAt = SystemClock.elapsedRealtime()
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            // El primero incluye crear toda la pantalla: no es un tirón.
            if (metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) return@OnFrameMetricsAvailableListener
            val tookMs = metrics.getMetric(FrameMetrics.TOTAL_DURATION) / NS_PER_MS
            val where = ReportTrail.recent().firstOrNull()?.screen?.name?.lowercase() ?: "otra"
            tally.frame(tookMs, budgetMs, where)
            if (tookMs >= SessionTally.STALL_MS) {
                val opening = if (SystemClock.elapsedRealtime() - openedAt < OPENING_MS) ", al abrir" else ""
                Faults.note(ErrorCode.APP_SCREEN_STALL, detail = "$tookMs ms en $where$opening")
            }
        }
        watching[activity] = listener
        activity.window.addOnFrameMetricsAvailableListener(listener, handler)
    }

    fun detach(activity: Activity) {
        watching.remove(activity)?.let(activity.window::removeOnFrameMetricsAvailableListener)
    }

    private fun budgetOf(activity: Activity): Long {
        @Suppress("DEPRECATION")
        val display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) activity.display else activity.windowManager.defaultDisplay
        val hz = display?.refreshRate?.takeIf { it > 0 } ?: DEFAULT_HZ
        return (MS_PER_S / hz).toLong()
    }

    private companion object {
        const val NS_PER_MS = 1_000_000L
        const val MS_PER_S = 1_000f
        const val DEFAULT_HZ = 60f
        const val OPENING_MS = 5_000L
    }
}
