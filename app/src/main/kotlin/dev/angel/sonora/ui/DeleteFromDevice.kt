package dev.angel.sonora.ui

import android.Manifest
import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.ContentResolver
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.nullOnFault
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.rememberSafeScope
import dev.angel.sonora.core.ui.component.SonoraDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Borra del teléfono los archivos de [tracks] (solo canciones locales). Android 11+ muestra su propia confirmación
 * (`MediaStore.createDeleteRequest`), así que no se pregunta dos veces. En Android 10 se confirma aquí y el sistema
 * pide permiso por cada archivo de otra app (`RecoverableSecurityException`); en 8–9 hace falta el permiso de escritura.
 * Lo de una carpeta elegida ya tiene permiso: se confirma aquí y se borra sin pasar por MediaStore; si además hay
 * canciones de MediaStore, primero se le piden al sistema y lo de las carpetas se borra al aceptar.
 * [onFinished] recibe true si se borró.
 */
@Composable
internal fun DeleteFromDevice(tracks: List<Track>, onFinished: (deleted: Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberSafeScope()
    val uris = tracks.filter { !it.isRemote }.map { it.uri.toUri() }
    val (documents, media) = uris.partition { DocumentsContract.isDocumentUri(context, it) }

    // Android 11+ borra él mismo lo de MediaStore, con su propia confirmación.
    val systemDeletes = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && media.isNotEmpty()

    lateinit var deleteNow: () -> Unit
    val askSystem = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        // Android 11+: el sistema ya borró lo suyo al aceptar; falta lo de las carpetas. Android 10: dio el permiso, falta borrar.
        if (result.resultCode == Activity.RESULT_OK) deleteNow() else onFinished(false)
    }
    val askWritePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) deleteNow() else onFinished(false)
    }
    deleteNow = {
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                val resolver = context.contentResolver
                when {
                    !deleteDocuments(resolver, documents) -> LegacyDelete.Failed
                    systemDeletes -> LegacyDelete.Done
                    else -> deleteLegacy(resolver, media)
                }
            }
            when (outcome) {
                is LegacyDelete.Done -> onFinished(true)
                is LegacyDelete.NeedsConsent -> askSystem.launch(IntentSenderRequest.Builder(outcome.request).build())
                LegacyDelete.NeedsPermission -> askWritePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                LegacyDelete.Failed -> onFinished(false)
            }
        }
    }

    fun start() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !systemDeletes) return deleteNow()
        val request = nullOnFault(ErrorCode.LIBRARY_DELETE) { MediaStore.createDeleteRequest(context.contentResolver, media) }
        if (request == null) onFinished(false) else askSystem.launch(IntentSenderRequest.Builder(request.intentSender).build())
    }

    if (uris.isEmpty()) {
        LaunchedEffect(Unit) { onFinished(false) }
        return
    }
    if (systemDeletes && documents.isEmpty()) {
        LaunchedEffect(tracks) { start() }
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
            TextButton(onClick = ::start) {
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

/** Archivos de las carpetas elegidas: false si alguno no se pudo borrar (carpeta de solo lectura, sin acceso…). */
private fun deleteDocuments(resolver: ContentResolver, uris: List<Uri>): Boolean = uris.all { uri ->
    try {
        DocumentsContract.deleteDocument(resolver, uri)
    } catch (
        @Suppress("TooGenericExceptionCaught") e: RuntimeException,
    ) {
        Faults.note(ErrorCode.LIBRARY_DELETE, e)
        false
    }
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
            @Suppress("TooGenericExceptionCaught") e: RuntimeException,
        ) {
            Faults.note(ErrorCode.LIBRARY_DELETE, e)
            return LegacyDelete.Failed
        }
    }
    return LegacyDelete.Done
}
