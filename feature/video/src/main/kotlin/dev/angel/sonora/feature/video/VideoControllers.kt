package dev.angel.sonora.feature.video

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Process
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession

/**
 * Quién puede conectarse al servicio de video. Los controles del sistema (notificación, pantalla de bloqueo, Bluetooth,
 * los widgets de música de Vivo y otras marcas) llegan como apps de sistema, con permiso de control de medios o por
 * la sesión de Android sin decir quiénes son; solo se rechaza a una app cualquiera que se conecta por su cuenta.
 */
internal object VideoControllers {
    /** Media3 da este nombre a un control que llega por la sesión de Android sin identificarse; Android ya lo autorizó. */
    const val PLATFORM_CONTROLLER = "android.media.session.MediaController"

    fun allows(isSelf: Boolean, isTrusted: Boolean, isSystem: Boolean, packageName: String): Boolean =
        isSelf || isTrusted || isSystem || packageName == PLATFORM_CONTROLLER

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
