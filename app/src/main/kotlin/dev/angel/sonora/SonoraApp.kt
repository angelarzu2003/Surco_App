package dev.angel.sonora

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import androidx.work.WorkManager
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.request.allowRgb565
import dagger.hilt.android.HiltAndroidApp
import dev.angel.sonora.core.domain.repository.UserDataFolder
import dev.angel.sonora.core.ui.performance.isLowEndDevice
import dev.angel.sonora.crash.CrashReports
import dev.angel.sonora.engine.streaming.download.OfflineKeeper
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

    override fun onCreate() {
        super.onCreate()
        CrashReports.install(this)
        // Reprograma las descargas pendientes (Android borra los trabajos al actualizar la app o al forzar
        // su cierre). WorkManager hace ese trabajo en su propio hilo; aquí solo se crea.
        WorkManager.getInstance(this)
        // La carpeta Sonora/ se mantiene al día sola (sin permiso no hace nada).
        userData.startAutoSave()
        // "Sin conexión": lo elegido se mantiene descargado (no toca al reproductor).
        offlineKeeper.start()
        // La preparación de YouTube ya no va aquí: Android también crea el proceso para la revisión diaria de versiones,
        // el widget o el aviso de "recién actualizada", y se bajaba el reproductor de YouTube sin que nadie abriera la
        // app (incluso con datos móviles). Ahora la hace MainViewModel al entrar.
    }

    /** Portadas: menos memoria y menor profundidad de color en teléfonos modestos, donde cuesta más que la nitidez. */
    override fun newImageLoader(context: PlatformContext): ImageLoader {
        val lowEnd = isLowEndDevice(this)
        return ImageLoader.Builder(context)
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, if (lowEnd) LOW_END_CACHE else DEFAULT_CACHE).build() }
            .allowRgb565(lowEnd)
            .build()
    }

    /** WorkManager se crea la primera vez que se usa, con los workers de descargas inyectados por Hilt. */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    private companion object {
        const val DEFAULT_CACHE = 0.2
        const val LOW_END_CACHE = 0.12
    }
}
