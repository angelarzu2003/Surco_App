package dev.angel.sonora.core.ui.component

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import dev.angel.sonora.core.domain.playback.LOCAL_NETWORK_PERMISSION
import dev.angel.sonora.core.domain.playback.LOCAL_NETWORK_SDK

/** Si Android ya deja a Surco hablar con los aparatos del Wi-Fi (Xbox, TV): siempre antes de Android 17. */
fun Context.hasLocalNetworkAccess(): Boolean = Build.VERSION.SDK_INT < LOCAL_NETWORK_SDK ||
    ContextCompat.checkSelfPermission(this, LOCAL_NETWORK_PERMISSION) == PackageManager.PERMISSION_GRANTED

/**
 * Desde Android 17, buscar la Xbox o la TV pide el permiso "Dispositivos cercanos" (red local); sin él Android bloquea la
 * búsqueda sin avisar. Devuelve la acción de buscar: si falta el permiso lo pide primero, y si se negó para siempre abre
 * los ajustes de la app. [onReady] corre después igual: el controlador avisa si sigue sin permiso.
 */
@Composable
fun rememberLocalNetworkAccess(onReady: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val ready by rememberUpdatedState(onReady)
    val ask = rememberPermissionRequest(LOCAL_NETWORK_PERMISSION) { ready() }
    return { if (context.hasLocalNetworkAccess()) ready() else ask() }
}

/**
 * Pide [permission]; si ya se negó para siempre, Android no vuelve a preguntar y se abren los ajustes de la app.
 * [onAnswer] corre cuando el usuario contesta, dijera lo que dijera.
 */
@Composable
internal fun rememberPermissionRequest(permission: String, onAnswer: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val answered by rememberUpdatedState(onAnswer)
    var asked by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        asked = true
        answered()
    }
    return {
        if (asked && activity?.shouldShowRequestPermissionRationale(permission) == false) {
            val settings = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            context.startActivity(settings)
        } else {
            launcher.launch(permission)
        }
    }
}
