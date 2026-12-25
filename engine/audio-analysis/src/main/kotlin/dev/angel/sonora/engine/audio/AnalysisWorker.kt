package dev.angel.sonora.engine.audio

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.config.RecommenderConfig
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.recommendation.AnalysisResult
import dev.angel.sonora.core.domain.recommendation.AnalysisScheduler
import dev.angel.sonora.core.domain.recommendation.AudioAnalyzer
import dev.angel.sonora.core.domain.recommendation.Recommender
import dev.angel.sonora.core.domain.recommendation.TrackFeaturesStore
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.CancellationException

/**
 * Analiza en tandas las canciones del teléfono que aún no tienen características y, con una red sin límite de datos,
 * un trozo de las canciones en línea que ya sonaron. Al terminar (o si WorkManager lo detiene) recalcula el perfil.
 */
@HiltWorker
class AnalysisWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val analyzer: AudioAnalyzer,
    private val store: TrackFeaturesStore,
    private val recommender: Recommender,
    private val config: RecommenderConfig,
    private val network: NetworkStatus,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        if (inputData.getBoolean(KEY_RETRY_FAILED, false)) store.clearFailures()
        val onPhone = analyzeOnPhone()
        // En línea: solo sin datos móviles (cada muestra son ~1–4 MB).
        val online = if (!isStopped && network.canStream.value && !network.isMetered.value) analyzePlayedOnline() else 0
        Log.i(TAG, "Analizadas: $onPhone en el teléfono, $online en línea")
        val analyzed = onPhone + online
        if (analyzed > 0) refreshProfile()
        return Result.success()
    }

    /** Locales y descargas, en tandas hasta terminar o hasta que WorkManager detenga el trabajo. */
    private suspend fun analyzeOnPhone(): Int {
        var analyzed = 0
        // Una pista que falló se reintenta en la próxima ejecución, no de inmediato en esta.
        val attempted = HashSet<Long>()
        while (!isStopped) {
            // Se piden de más para saltar las que ya fallaron en esta ejecución sin quedarse sin pendientes.
            val batch = store.pending(analyzer.version, config.analysisMaxAttempts, config.analysisBatchSize + attempted.size)
                .filter { attempted.add(it.id.value) }
            if (batch.isEmpty()) break
            analyzed += analyzeAll(batch)
        }
        return analyzed
    }

    private suspend fun analyzePlayedOnline(): Int =
        analyzeAll(store.pendingPlayedOnline(analyzer.version, config.analysisMaxAttempts, config.onlineAnalysisPerRun))

    private suspend fun analyzeAll(tracks: List<Track>): Int {
        var analyzed = 0
        for (track in tracks) {
            if (isStopped) break
            if (analyze(track)) analyzed++
        }
        return analyzed
    }

    /**
     * true si quedó analizada. El intento se anota antes de llamar al motor: los fallos de Rust ya llegan como
     * InternalException, pero si un archivo dañado tumba el proceso de otra forma (memoria, decodificador de Android), el
     * intento ya contó y la canción deja de pedirse en vez de cerrar la app en cada
     * ejecución.
     */
    private suspend fun analyze(track: Track): Boolean {
        store.markAttempt(track.id, analyzer.version)
        val result = try {
            analyzer.analyze(track)
        } catch (e: CancellationException) {
            throw e
        } catch (
            // Una canción que falla de una forma inesperada no deja a las demás sin analizar.
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            Faults.note(ErrorCode.LIBRARY_ANALYSIS, e)
            AnalysisResult.Failed(e.javaClass.simpleName, permanent = false)
        }
        return when (result) {
            is AnalysisResult.Done -> {
                store.put(result.features)
                true
            }

            is AnalysisResult.Failed -> {
                // Solo el id y el motivo (sin títulos ni rutas) para entender fallos con `adb logcat`.
                Log.w(TAG, "Pista ${track.id.value} sin analizar: ${result.reason}")
                // El intento normal ya quedó anotado; solo falta marcar los que no tiene caso repetir.
                if (result.permanent) store.markFailed(track.id, analyzer.version, permanent = true)
                false
            }
        }
    }

    private suspend fun refreshProfile() {
        try {
            recommender.refresh()
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            // El perfil se rehace en la próxima ejecución; el análisis ya quedó guardado.
            Faults.note(ErrorCode.LIBRARY_ANALYSIS, e)
        }
    }

    internal companion object {
        const val KEY_RETRY_FAILED = "retry_failed"
        private const val TAG = "SonoraAnalysis"
    }
}

class WorkManagerAnalysisScheduler @Inject constructor(@ApplicationContext private val context: Context) : AnalysisScheduler {

    private val workManager get() = WorkManager.getInstance(context)

    /**
     * Plan: "solo cargando". Antes también pedía el teléfono inactivo, y esa combinación algunos fabricantes (el Vivo
     * entre ellos) casi nunca la dan: el análisis no corría. UPDATE: a quien ya lo tenía programado le cambia las
     * condiciones sin reiniciar la cuenta.
     */
    override fun schedulePeriodic() {
        val constraints = Constraints.Builder().setRequiresCharging(true).setRequiresBatteryNotLow(true).build()
        val request = PeriodicWorkRequestBuilder<AnalysisWorker>(PERIOD_HOURS, TimeUnit.HOURS).setConstraints(constraints).build()
        workManager.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /** "Analizar ahora" en Tus datos y el primer uso: sin esperar a la carga. */
    override fun runNow(retryFailed: Boolean) {
        val request = OneTimeWorkRequestBuilder<AnalysisWorker>()
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
            .setInputData(workDataOf(AnalysisWorker.KEY_RETRY_FAILED to retryFailed))
            .build()
        // Pedido a mano reemplaza lo que estuviera en cola; el automático no interrumpe uno en marcha.
        workManager.enqueueUniqueWork(NOW, if (retryFailed) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, request)
    }

    private companion object {
        const val PERIODIC = "audio-analysis"
        const val NOW = "audio-analysis-now"
        const val PERIOD_HOURS = 12L
    }
}
