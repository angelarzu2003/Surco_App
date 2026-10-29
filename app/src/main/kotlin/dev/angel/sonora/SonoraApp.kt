package dev.angel.sonora

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import androidx.work.WorkManager
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

/** Sin trabajo pesado al arrancar: el escaneo empieza cuando hay permiso y la UI ya está visible. */
@HiltAndroidApp
class SonoraApp :
    Application(),
    Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory

    override fun onCreate() {
        super.onCreate()
        // Reprograma las descargas pendientes (Android borra los trabajos al actualizar la app o al forzar
        // su cierre). WorkManager hace ese trabajo en su propio hilo; aquí solo se crea.
        WorkManager.getInstance(this)
    }

    /** WorkManager se crea la primera vez que se usa, con los workers de descargas inyectados por Hilt. */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()
}
