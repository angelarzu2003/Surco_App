package dev.angel.sonora.ui

import android.Manifest
import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.ContentResolver
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.ui.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.angel.sonora.core.ui.component.SonoraDialog

/**
 * Borra del teléfono los archivos de [tracks] (solo canciones locales). Android 11+ muestra su propia confirmación
 * (`MediaStore.createDeleteRequest`), así que no se pregunta dos veces. En Android 10 se confirma aquí y el sistema
 * pide permiso por cada archivo de otra app (`RecoverableSecurityException`); en 8–9 hace falta el permiso de escritura.
 * [onFinished] recibe true si se borró.
 */
@Composable
internal fun DeleteFromDevice(tracks: List<Track>, onFinished: (deleted: Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uris = tracks.filter { !it.isRemote }.map { it.uri.toUri() }

    lateinit var deleteNow: () -> Unit
    val askSystem = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        when {
            result.resultCode != Activity.RESULT_OK -> onFinished(false)

            // Android 11+: el sistema ya borró al aceptar. Android 10: aceptó el permiso, falta borrar.
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> onFinished(true)

            else -> deleteNow()
        }
    }
    val askWritePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) deleteNow() else onFinished(false)
    }
    deleteNow = {
        scope.launch {
            val outcome = withContext(Dispatchers.IO) { deleteLegacy(context.contentResolver, uris) }
            when (outcome) {
                is LegacyDelete.Done -> onFinished(true)
                is LegacyDelete.NeedsConsent -> askSystem.launch(IntentSenderRequest.Builder(outcome.request).build())
                LegacyDelete.NeedsPermission -> askWritePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                LegacyDelete.Failed -> onFinished(false)
            }
        }
    }

    if (uris.isEmpty()) {
        LaunchedEffect(Unit) { onFinished(false) }
        return
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        LaunchedEffect(tracks) {
            val request = MediaStore.createDeleteRequest(context.contentResolver, uris)
            askSystem.launch(IntentSenderRequest.Builder(request.intentSender).build())
        }
        return
    }
    SonoraDialog(
        onDismissRequest = { onFinished(false) },
        title = { Text(stringResource(R.string.delete_confirm_title)) },
        text = {
            Text(
                if (uris.size == 1) {
                    stringResource(R.string.delete_confirm_one, tracks.first { !it.isRemote }.title)
                } else {
                    pluralStringResource(R.plurals.delete_confirm_many, uris.size, uris.size)
                },
            )
        },
        confirmButton = {
            TextButton(onClick = deleteNow) {
                Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = { onFinished(false) }) { Text(stringResource(R.string.action_cancel)) } },
    )
}

private sealed interface LegacyDelete {
    data object Done : LegacyDelete
    data class NeedsConsent(val request: android.content.IntentSender) : LegacyDelete
    data object NeedsPermission : LegacyDelete
    data object Failed : LegacyDelete
}

/** Android 8–10: se borra uno por uno; el primero que pida permiso detiene el lote (se reintenta al concederlo). */
private fun deleteLegacy(resolver: ContentResolver, uris: List<Uri>): LegacyDelete {
    for (uri in uris) {
        try {
            resolver.delete(uri, null, null)
        } catch (e: SecurityException) {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && e is RecoverableSecurityException) {
                LegacyDelete.NeedsConsent(e.userAction.actionIntent.intentSender)
            } else {
                LegacyDelete.NeedsPermission
            }
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: RuntimeException,
        ) {
            return LegacyDelete.Failed
        }
    }
    return LegacyDelete.Done
}
