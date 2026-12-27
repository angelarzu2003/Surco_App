package dev.angel.sonora.core.data.quality

import android.app.ActivityManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.content.edit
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
class JobQualityReviewWork @Inject constructor(@ApplicationContext private val context: Context, private val request: ReviewRequest) :
    QualityReviewWork {
    private val jobs: JobScheduler get() = context.getSystemService(JobScheduler::class.java)
    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    /** Hasta esta hora se deja descansar a las páginas: volver a abrir la app no es motivo para insistirles antes. */
    private var restUntil: Long
        get() = prefs.getLong(KEY_REST_UNTIL, 0)
        set(value) = prefs.edit { putLong(KEY_REST_UNTIL, value) }

    private val rests: Boolean get() = System.currentTimeMillis() < restUntil && jobs.getPendingJob(JOB_ID) != null

    /** Se pidió desde que se abrió la app y el teléfono no lo ha cortado: ya empezó, o empieza en cuanto haya red. */
    @Volatile private var onItsWay = false

    /** Android no avisa cómo va un trabajo: lo cuenta [QualityReviewJob]. */
    private val current by lazy {
        MutableStateFlow(
            when {
                !request.unfinished && jobs.getPendingJob(JOB_ID) == null -> WorkPhase.STOPPED
                rests -> WorkPhase.RESTING
                else -> WorkPhase.WAITING
            },
        )
    }

    override val phase: Flow<WorkPhase> = flow { emitAll(current) }

    override fun resume(wifiOnly: Boolean) {
        // Uno que no es "del usuario" (se pidió sin la app a la vista) no puede seguir con el teléfono dormido.
        val goesOn = onItsWay && jobs.getPendingJob(JOB_ID)?.isUserInitiated == true
        if (!goesOn && !rests) schedule(wifiOnly)
    }

    override fun schedule(wifiOnly: Boolean) {
        // El de la primera 3.0.2 experimental, que todavía puede estar esperando.
        WorkManager.getInstance(context).cancelUniqueWork(WorkManagerQualityReviewWork.WORK_NAME)
        restUntil = 0
        onItsWay = true
        current.value = WorkPhase.WAITING
        // Android solo lo acepta con la app a la vista; si no lo está, corre como un trabajo normal.
        if (jobs.schedule(job(wifiOnly, byUser = true)) != JobScheduler.RESULT_SUCCESS) jobs.schedule(job(wifiOnly, byUser = false))
    }

    override fun cancel() {
        onItsWay = false
        jobs.cancel(JOB_ID)
        current.value = WorkPhase.STOPPED
    }

    internal fun started() {
        onItsWay = true
        restUntil = 0
        current.value = WorkPhase.RUNNING
    }

    /**
     * [done]: ya no queda ninguna por buscar. Si no, las páginas dejaron de contestar y descansa un rato. Con la app fuera de
     * la vista puede que no fueran ellas, sino el teléfono dejándola sin red: en ese caso, al volver sigue de inmediato.
     */
    internal fun ended(done: Boolean) {
        onItsWay = false
        restUntil = if (!done && onScreen()) System.currentTimeMillis() + REST.inWholeMilliseconds else 0
        current.value = if (done) WorkPhase.STOPPED else WorkPhase.RESTING
    }

    private fun onScreen(): Boolean {
        val me = ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState)
        return me.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }

    /** El teléfono lo cortó: Android lo sigue cuando pueda y, si no, al volver a abrir la app ([resume]). */
    internal fun cut() {
        onItsWay = false
        current.value = WorkPhase.RESTING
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
        private const val PREFS = "mejorar_calidad_trabajo"
        private const val KEY_REST_UNTIL = "descansa_hasta"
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
        work.started()
        running = scope.launch {
            val done = nullOnFault(ErrorCode.LIBRARY_BETTER_VERSION) {
                analysis.run { show(params, it) }.also { if (it) notices.announce(analysis.improvable()) }
            } ?: false
            work.ended(done)
            jobFinished(params, !done)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return when (params.stopReason) {
            // Se pausó o se pidió de nuevo: ya lo contó quien lo hizo.
            JobParameters.STOP_REASON_CANCELLED_BY_APP -> false

            // Cerraron Surco desde Android, que ya no lo vuelve a poner. No es una pausa: sigue al abrir la app.
            JobParameters.STOP_REASON_USER -> false.also { work.cut() }

            else -> true.also { work.cut() }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun show(params: JobParameters, progress: QualityProgress?) =
        setNotification(params, QualityNotices.PROGRESS_ID, notices.progress(progress), JOB_END_NOTIFICATION_POLICY_REMOVE)
}
