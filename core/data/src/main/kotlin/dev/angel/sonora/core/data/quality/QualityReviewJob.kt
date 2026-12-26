package dev.angel.sonora.core.data.quality

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.work.WorkManager
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.backgroundScope
import dev.angel.sonora.core.domain.diagnostics.nullOnFault
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch

/**
 * Desde Android 14, la búsqueda es una transferencia pedida por el usuario. Un trabajo normal no puede empezar con el teléfono
 * dormido: al de antes le bastaban 5 segundos sin red para terminar, y ya no volvía hasta despertarlo (emulador, 25/12).
 * Estas sí pueden, y no gastan el cupo de trabajos que pone Android 16.
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
@Singleton
class JobQualityReviewWork @Inject constructor(@ApplicationContext private val context: Context) : QualityReviewWork {
    private val jobs: JobScheduler get() = context.getSystemService(JobScheduler::class.java)

    /** Android no avisa cómo va un trabajo: lo cuenta [QualityReviewJob]. Uno de antes de abrir la app ya había empezado. */
    private val current by lazy {
        MutableStateFlow(if (jobs.getPendingJob(JOB_ID) == null) WorkPhase.STOPPED else WorkPhase.RESTING)
    }

    override val phase: Flow<WorkPhase> = flow { emitAll(current) }

    override fun schedule(wifiOnly: Boolean) {
        // El de la primera 3.0.2 experimental, que todavía puede estar esperando.
        WorkManager.getInstance(context).cancelUniqueWork(WorkManagerQualityReviewWork.WORK_NAME)
        report(WorkPhase.WAITING)
        // Android solo lo acepta con la app a la vista; si no lo está, corre como un trabajo normal.
        if (jobs.schedule(job(wifiOnly, byUser = true)) != JobScheduler.RESULT_SUCCESS) jobs.schedule(job(wifiOnly, byUser = false))
    }

    override fun cancel() {
        jobs.cancel(JOB_ID)
        report(WorkPhase.STOPPED)
    }

    internal fun report(phase: WorkPhase) {
        current.value = phase
    }

    private fun job(wifiOnly: Boolean, byUser: Boolean): JobInfo =
        JobInfo.Builder(JOB_ID, ComponentName(context, QualityReviewJob::class.java))
            .setUserInitiated(byUser)
            .setRequiredNetworkType(if (wifiOnly) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY)
            .setBackoffCriteria(REST.inWholeMilliseconds, JobInfo.BACKOFF_POLICY_LINEAR)
            .setPersisted(true)
            .build()

    internal companion object {
        /** Fuera de [WORK_MANAGER_JOB_IDS]. */
        const val JOB_ID = 1_000_000

        /** Si las páginas dejan de contestar: 10 minutos, luego 20, 30… */
        val REST = 10.minutes
    }
}

/** El trabajo de [JobQualityReviewWork]. Si Android lo corta (sin Wi-Fi, el teléfono caliente), lo sigue después donde iba. */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
@AndroidEntryPoint
class QualityReviewJob : JobService() {
    @Inject lateinit var analysis: QualityAnalysis

    @Inject lateinit var notices: QualityNotices

    @Inject lateinit var work: JobQualityReviewWork

    private val scope = backgroundScope(Dispatchers.Default, ErrorCode.LIBRARY_BETTER_VERSION)
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        show(params, null)
        work.report(WorkPhase.RUNNING)
        running = scope.launch {
            val done = nullOnFault(ErrorCode.LIBRARY_BETTER_VERSION) {
                analysis.run { show(params, it) }.also { if (it) notices.announce(analysis.improvable()) }
            } ?: false
            work.report(if (done) WorkPhase.STOPPED else WorkPhase.RESTING)
            jobFinished(params, !done)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return when (params.stopReason) {
            // Se pausó o se pidió de nuevo: ya lo contó quien lo hizo.
            JobParameters.STOP_REASON_CANCELLED_BY_APP -> false

            JobParameters.STOP_REASON_USER -> false.also { work.report(WorkPhase.STOPPED) }

            else -> true.also { work.report(WorkPhase.RESTING) }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun show(params: JobParameters, progress: QualityProgress?) =
        setNotification(params, QualityNotices.PROGRESS_ID, notices.progress(progress), JOB_END_NOTIFICATION_POLICY_REMOVE)
}
