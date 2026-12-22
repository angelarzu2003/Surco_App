package dev.angel.sonora.engine.streaming.download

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
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.repository.Diagnostics
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/**
 * Repaso diario de "Sin conexión", aunque no se abra la app: pone en cola lo que falte (tus más escuchadas cambian con
 * lo que escuchas) y vuelve a intentar lo que falló. Corre con la red elegida, batería suficiente y, si se pidió, solo
 * mientras el teléfono carga.
 */
@HiltWorker
class OfflineRefreshWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val keeper: OfflineKeeper,
    private val diagnostics: Diagnostics,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val queued = keeper.refresh()
        if (queued > 0) diagnostics.event("sin conexión", "repaso diario: $queued canciones por bajar")
        return Result.success()
    }
}

/** Cuándo corre el repaso: null = nada que mantener (se cancela). */
data class OfflineRefreshPlan(val wifiOnly: Boolean, val whileCharging: Boolean) {
    companion object {
        fun of(settings: StreamingSettings): OfflineRefreshPlan? =
            if (OfflineKeep.of(settings).isEmpty) null else OfflineRefreshPlan(settings.downloadOnWifiOnly, settings.keepWhileCharging)
    }
}

/** Programa o cancela [OfflineRefreshWorker]; al cambiar Wi-Fi o cargador se actualizan sus condiciones. */
class OfflineRefresh @Inject constructor(@ApplicationContext private val context: Context) {
    fun schedule(plan: OfflineRefreshPlan?) {
        val work = WorkManager.getInstance(context)
        if (plan == null) {
            work.cancelUniqueWork(WORK_NAME)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (plan.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .setRequiresStorageNotLow(true)
            .setRequiresCharging(plan.whileCharging)
            .build()
        val request = PeriodicWorkRequestBuilder<OfflineRefreshWorker>(1, TimeUnit.DAYS).setConstraints(constraints).build()
        work.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    private companion object {
        const val WORK_NAME = "sin-conexion-repaso"
    }
}
