package dev.angel.sonora.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.IntentCompat
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.io.File

/**
 * Instala la versión nueva con el instalador de Android en vez de abrir el archivo. Desde Android 12, una app que se
 * actualiza a sí misma (con su misma firma) puede hacerlo sin la pregunta "¿Actualizar?"; si Android la pide igual
 * (versiones anteriores, o la primera vez si la instaló otra app), se muestra y se sigue de ahí.
 */
internal object SelfInstaller {
    fun install(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val id = installer.createSession(params)
        var sent = false
        try {
            installer.openSession(id).use { session ->
                session.openWrite(APK_NAME, 0, apk.length()).use { output ->
                    apk.inputStream().use { it.copyTo(output) }
                    session.fsync(output)
                }
                session.commit(statusReceiver(context, id))
            }
            sent = true
        } finally {
            if (!sent) discard(installer, id)
        }
    }

    /** Sin espacio, por ejemplo: Android guarda la copia a medias de cada intento (unos 100 MB) hasta que se descarta. */
    private fun discard(installer: PackageInstaller, id: Int) {
        try {
            installer.abandonSession(id)
        } catch (_: SecurityException) {
            // Android ya la había descartado.
        }
    }

    /** Android escribe el resultado en este Intent: por eso mutable, y explícito para que solo lo reciba Sonora. */
    private fun statusReceiver(context: Context, id: Int) = PendingIntent.getBroadcast(
        context,
        id,
        Intent(context, InstallResultReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
    ).intentSender

    private const val APK_NAME = "sonora.apk"
}

/** Resultado de la instalación: si Android pide confirmar, se abre su pregunta; si falla, el cuadro lo dice. */
class InstallResultReceiver : BroadcastReceiver() {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Updates {
        fun updates(): GitHubUpdateNotice
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION ->
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                    ?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

            PackageInstaller.STATUS_SUCCESS -> Unit

            else -> EntryPointAccessors.fromApplication(context, Updates::class.java).updates().onInstallFailed(status)
        }
    }
}

/**
 * Recién actualizada, Android cerró la app. Desde Android 10 una app no puede abrir su pantalla desde segundo plano
 * (se probó también con una alarma: Android 13 la bloquea igual), así que aparece un aviso destacado "Sonora se
 * actualizó · toca para abrir". El intento directo queda para los teléfonos que sí lo permiten.
 */
class UpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        UpdateCheckWorker.notifyUpdated(context)
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) ?: return
        runCatching { context.startActivity(open) }
    }
}
