package dev.angel.sonora

import android.app.Application
import android.os.SystemClock
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import androidx.work.WorkManager
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.request.allowRgb565
import dagger.hilt.android.HiltAndroidApp
import dev.angel.sonora.core.data.quality.WORK_MANAGER_JOB_IDS
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.repository.Diagnostics
import dev.angel.sonora.core.domain.repository.UserDataFolder
import dev.angel.sonora.core.domain.streaming.QualityImprover
import dev.angel.sonora.core.ui.component.ArtworkSizeInterceptor
import dev.angel.sonora.core.ui.performance.isLowEndDevice
import dev.angel.sonora.crash.AppDiagnostics
import dev.angel.sonora.crash.CrashReports
import dev.angel.sonora.crash.ExitReasons
import dev.angel.sonora.engine.streaming.download.DownloadMover
import dev.angel.sonora.engine.streaming.download.OfflineCoverStore
import dev.angel.sonora.engine.streaming.download.OfflineKeeper
import dev.angel.sonora.health.MemoryNotes
import dev.angel.sonora.health.SessionNotes
import javax.inject.Inject

/** Sin trabajo pesado al arrancar: el escaneo empieza cuando hay permiso y la UI ya está visible. */
@HiltAndroidApp
class SonoraApp :
    Application(),
    Configuration.Provider,
    SingletonImageLoader.Factory {

    @Inject lateinit var workerFactory: HiltWorkerFactory

    @Inject lateinit var userData: UserDataFolder

    @Inject lateinit var offlineKeeper: OfflineKeeper

    @Inject lateinit var downloadMover: DownloadMover

    @Inject lateinit var offlineCovers: OfflineCoverStore

    @Inject lateinit var qualityImprover: QualityImprover

    @Inject lateinit var diagnostics: Diagnostics

    @Inject lateinit var sessionNotes: SessionNotes

    private val memoryNotes = MemoryNotes()

    override fun onCreate() {
        super.onCreate()
        CrashReports.install(this)
        AppDiagnostics.log = diagnostics
        sessionNotes.start(this)
        diagnostics.event("inicio", "abre la app")
        // Cómo se cerró las veces anteriores (motor nativo, congelada): Android lo cuenta; se pregunta en otro hilo.
        Thread({ ExitReasons.collect(this, diagnostics) }, "salidas").apply { isDaemon = true }.start()
        // Reprograma las descargas pendientes (Android borra los trabajos al actualizar la app o al forzar
        // su cierre). WorkManager hace ese trabajo en su propio hilo; aquí solo se crea.
        WorkManager.getInstance(this)
        // La carpeta Sonora/ se mantiene al día sola (sin permiso no hace nada).
        userData.startAutoSave()
        // "Sin conexión": lo elegido se mantiene descargado (no toca al reproductor).
        offlineKeeper.start()
        // Las canciones que quedaron en la memoria privada pasan a Surco/.
        downloadMover.start()
        // Las portadas de lo descargado se guardan con la canción.
        offlineCovers.start()
        // "Mejorar calidad": cada canción cambia a su versión nueva en cuanto termina de bajar, y la de antes se borra.
        qualityImprover.start()
        // La preparación de YouTube ya no va aquí: Android también crea el proceso para la revisión diaria de versiones,
        // el widget o el aviso de "recién actualizada", y se bajaba el reproductor de YouTube sin que nadie abriera la
        // app (incluso con datos móviles). Ahora la hace MainViewModel al entrar.
    }

    /** Android pide liberar memoria: si después se cierra, el registro lo dice. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // El nivel 20 (UI_HIDDEN) solo dice que la app pasó a segundo plano: antes se anotaba como "poca memoria" cada vez
        // que se salía de la app y el registro se llenaba de avisos falsos (19/12).
        val note = when {
            level >= TRIM_MEMORY_BACKGROUND -> "en segundo plano y Android pide memoria (nivel $level)"
            level >= TRIM_MEMORY_RUNNING_LOW && level < TRIM_MEMORY_UI_HIDDEN -> "poca memoria (nivel $level)"
            else -> return
        }
        if (memoryNotes.isNew(level, SystemClock.elapsedRealtime())) diagnostics.event("memoria", note)
    }

    /** Portadas: menos memoria y menor profundidad de color en teléfonos modestos, donde cuesta más que la nitidez. */
    override fun newImageLoader(context: PlatformContext): ImageLoader {
        val lowEnd = isLowEndDevice(this)
        return ImageLoader.Builder(context)
            .components { add(ArtworkSizeInterceptor(offlineCovers)) }
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, if (lowEnd) LOW_END_CACHE else DEFAULT_CACHE).build() }
            .allowRgb565(lowEnd)
            .build()
    }

    /** WorkManager se crea la primera vez que se usa, con los workers de descargas inyectados por Hilt. */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .setJobSchedulerJobIdRange(WORK_MANAGER_JOB_IDS.first, WORK_MANAGER_JOB_IDS.last)
            // Con la memoria del teléfono llena WorkManager no puede abrir su base: sin esto cerraba la app a los segundos
            // de abrirla. Lo pendiente se retoma al volver a abrir Surco con espacio.
            .setInitializationExceptionHandler { Faults.note(ErrorCode.PHONE_LOW_SPACE, it) }
            .setSchedulingExceptionHandler { Faults.note(ErrorCode.DOWNLOAD_UPKEEP, it) }
            .build()

    private companion object {
        const val DEFAULT_CACHE = 0.2
        const val LOW_END_CACHE = 0.12
    }
}
