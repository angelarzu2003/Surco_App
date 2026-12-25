package dev.angel.sonora.core.ui.folders

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults

/**
 * Pide permiso para la carpeta `Sonora/` (ADR 0029): en Android 11+ abre el ajuste "Acceso a todos los archivos" (no
 * existe como ventana de permiso); en Android 10 o menos, el permiso de almacenamiento. [onResult] se llama al volver,
 * se haya dado o no.
 */
@Composable
fun rememberFilesAccessRequest(onResult: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val result by rememberUpdatedState(onResult)
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result() }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { result() }
    return {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val forApp = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", context.packageName, null))
            // Algunas capas de fabricante solo tienen la lista general de apps; y alguna, ninguna de las dos: ahí se sigue sin
            // el permiso en vez de cerrar la app.
            val opened = settings.open(forApp) || settings.open(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            if (!opened) result()
        } else {
            permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }
}

private fun ActivityResultLauncher<Intent>.open(screen: Intent): Boolean = try {
    launch(screen)
    true
} catch (e: ActivityNotFoundException) {
    Faults.note(ErrorCode.PHONE_NO_PICKER, e)
    false
}
