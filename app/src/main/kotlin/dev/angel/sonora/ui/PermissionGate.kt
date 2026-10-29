package dev.angel.sonora.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.EmptyState
import dev.angel.sonora.core.ui.glass.AmbientBackground
import dev.angel.sonora.core.ui.component.PrimaryButton

private val audioPermission: String
    get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

/** Pide "Música y audio" antes de mostrar la app; si se negó para siempre, lleva a los ajustes. */
@Composable
fun PermissionGate(onGranted: () -> Unit, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    fun isGranted() = ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED

    var granted by remember { mutableStateOf(isGranted()) }
    var askedOnce by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        askedOnce = true
    }

    // Si el usuario lo activa desde Ajustes y vuelve, se detecta al reanudar.
    LifecycleResumeEffect(Unit) {
        granted = isGranted()
        onPauseOrDispose {}
    }
    LaunchedEffect(granted) { if (granted) onGranted() }

    if (granted) {
        content()
        return
    }

    val permanentlyDenied = askedOnce && activity?.shouldShowRequestPermissionRationale(audioPermission) == false
    Box(Modifier.fillMaxSize()) {
        AmbientBackground(artworkUri = null)
        EmptyState(
            modifier = Modifier.safeDrawingPadding(),
            icon = Icons.Rounded.LibraryMusic,
            title = stringResource(R.string.permission_title),
            message = stringResource(
                if (permanentlyDenied) R.string.permission_denied_message else R.string.permission_message,
            ),
            action = {
                if (permanentlyDenied) {
                    PrimaryButton(onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                        )
                    }) { Text(stringResource(R.string.action_open_app_settings)) }
                } else {
                    PrimaryButton(onClick = { launcher.launch(audioPermission) }) {
                        Text(stringResource(R.string.action_grant_permission))
                    }
                }
            },
        )
    }
}
