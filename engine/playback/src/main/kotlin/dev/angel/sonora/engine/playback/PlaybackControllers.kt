package dev.angel.sonora.engine.playback

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Process
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession

/**
 * Quién puede conectarse al servicio de música (S6). La misma regla que `VideoControllers` del reproductor de videos
 * (copiada a propósito: `engine:playback` y `engine:video` no dependen uno del otro) más Android Auto y los asistentes:
 * los controles del sistema (notificación, pantalla de bloqueo, Bluetooth, los widgets de música de Vivo) llegan como
 * apps de sistema, con permiso de control de medios o por la sesión de Android sin decir quiénes son. Solo se rechaza a
 * una app cualquiera que se conecta por su cuenta para pausar, saltar o cambiar la cola.
 */
internal object PlaybackControllers {
    /** Media3 da este nombre a un control que llega por la sesión de Android sin identificarse; Android ya lo autorizó. */
    const val PLATFORM_CONTROLLER = "android.media.session.MediaController"

    /** Pueden además explorar la biblioteca (carpetas y búsqueda de Android Auto). */
    val TRUSTED_BROWSERS = setOf(
        "com.google.android.projection.gearhead", // Android Auto
        "com.google.android.carassistant",
    )

    /**
     * Pueden conectarse aunque no sean de sistema: en teléfonos sin los servicios de Google de fábrica (como el Vivo del
     * dueño) la app de Google se instala aparte, y es la que atiende "pon <artista> en Surco".
     */
    val TRUSTED_CONTROLLERS = TRUSTED_BROWSERS + "com.google.android.googlequicksearchbox"

    fun allows(isSelf: Boolean, isTrusted: Boolean, isSystem: Boolean, packageName: String): Boolean =
        isSelf || isTrusted || isSystem || packageName == PLATFORM_CONTROLLER || packageName in TRUSTED_CONTROLLERS

    @OptIn(UnstableApi::class)
    fun allows(context: Context, controller: MediaSession.ControllerInfo): Boolean = allows(
        isSelf = controller.packageName == context.packageName,
        isTrusted = controller.isTrusted,
        isSystem = isSystemApp(context, controller.uid, controller.packageName),
        packageName = controller.packageName,
    )

    private fun isSystemApp(context: Context, uid: Int, packageName: String): Boolean {
        if (uid in 0 until Process.FIRST_APPLICATION_UID) return true
        val info = try {
            context.packageManager.getApplicationInfo(packageName, 0)
        } catch (
            // Una app que no podemos ver no es de sistema: las de sistema siempre son visibles.
            @Suppress("SwallowedException") e: PackageManager.NameNotFoundException,
        ) {
            return false
        }
        return info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
    }
}
