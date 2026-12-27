package dev.angel.sonora.core.data.quality

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/** Cómo va el trabajo de fondo: [WAITING] todavía no empieza; [RESTING] ya empezó y espera para seguir. */
enum class WorkPhase { STOPPED, WAITING, RUNNING, RESTING }

/**
 * Los números de trabajo que reparte WorkManager (las descargas y lo demás), uno nuevo cada vez. Los trabajos propios usan
 * otros: Android guarda uno solo por número, y sin esto, tras miles de descargas, una le quitaba el suyo a la búsqueda.
 */
val WORK_MANAGER_JOB_IDS = 0..999_999

/** La búsqueda de "Mejorar calidad" como trabajo de Android. */
interface QualityReviewWork {
    val phase: Flow<WorkPhase>

    /** Empieza ya, aunque estuviera descansando. */
    fun schedule(wifiOnly: Boolean)

    /** Con la app a la vista: empieza si no estaba en marcha (nunca empezó, o el teléfono quitó el trabajo). */
    fun resume(wifiOnly: Boolean)

    fun cancel()
}

/** Para Android 13 o anterior; desde el 14, [JobQualityReviewWork]. */
class WorkManagerQualityReviewWork @Inject constructor(@ApplicationContext private val context: Context) : QualityReviewWork {
    private val works: WorkManager get() = WorkManager.getInstance(context)

    override val phase: Flow<WorkPhase> =
        flow { emitAll(works.getWorkInfosForUniqueWorkFlow(WORK_NAME)) }.map(::workPhase).distinctUntilChanged()

    override fun schedule(wifiOnly: Boolean) = enqueue(wifiOnly, ExistingWorkPolicy.REPLACE)

    /** WorkManager vuelve a poner solo los trabajos que quitó el teléfono. */
    override fun resume(wifiOnly: Boolean) = enqueue(wifiOnly, ExistingWorkPolicy.KEEP)

    private fun enqueue(wifiOnly: Boolean, ifThereIsOne: ExistingWorkPolicy) {
        val network = if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val request = OneTimeWorkRequestBuilder<QualityReviewWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(network).build())
            .setBackoffCriteria(BackoffPolicy.LINEAR, REST_MINUTES, TimeUnit.MINUTES)
            .build()
        works.enqueueUniqueWork(WORK_NAME, ifThereIsOne, request)
    }

    override fun cancel() {
        works.cancelUniqueWork(WORK_NAME)
    }

    internal companion object {
        const val WORK_NAME = "improve-quality"

        /** Si las páginas dejan de contestar: 10 minutos, luego 20, 30… */
        private const val REST_MINUTES = 10L
    }
}

internal fun workPhase(works: List<WorkInfo>): WorkPhase {
    val work = works.firstOrNull { !it.state.isFinished }
    return when {
        work == null -> WorkPhase.STOPPED
        work.state == WorkInfo.State.RUNNING -> WorkPhase.RUNNING
        work.runAttemptCount > 0 -> WorkPhase.RESTING
        else -> WorkPhase.WAITING
    }
}
