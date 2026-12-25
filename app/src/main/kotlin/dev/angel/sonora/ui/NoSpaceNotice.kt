package dev.angel.sonora.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.storage.StorageManager
import android.provider.Settings
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.angel.sonora.R
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.nullOnFault
import dev.angel.sonora.core.ui.component.SonoraDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Con la memoria del teléfono llena la base no abre y las pantallas se quedan cargando: parecía que la música se había
 * borrado. Primero se le pide lugar a Android; si no lo hay, aquí se dice qué pasa y se ofrece liberar espacio. Con lugar,
 * las pantallas se llenan solas.
 */
@Composable
internal fun NoSpaceNotice() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    var full by remember { mutableStateOf(false) }
    // "Ahora no" vale mientras Surco siga abierta: no se repite en cada regreso.
    var ignored by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            full = withContext(Dispatchers.IO) { !context.makeRoom() }
        }
    }
    if (!full || ignored) return
    SonoraDialog(
        onDismissRequest = { ignored = true },
        title = { Text(stringResource(R.string.no_space_title)) },
        text = { Text(stringResource(R.string.no_space_message)) },
        confirmButton = { TextButton(onClick = context::openStorageSettings) { Text(stringResource(R.string.no_space_free)) } },
        dismissButton = { TextButton(onClick = { ignored = true }) { Text(stringResource(R.string.no_space_later)) } },
    )
}

/** true si hay lugar para trabajar. Si no lo hay, Android lo puede hacer borrando lo que otras apps guardan de paso (su caché). */
private fun Context.makeRoom(): Boolean {
    if (filesDir.usableSpace >= FULL_BELOW_BYTES) return true
    val storage = getSystemService(StorageManager::class.java)
    nullOnFault(ErrorCode.PHONE_LOW_SPACE) { storage.allocateBytes(storage.getUuidForPath(filesDir), FULL_BELOW_BYTES) }
    return filesDir.usableSpace >= FULL_BELOW_BYTES
}

private fun Context.openStorageSettings() {
    for (action in listOf(StorageManager.ACTION_MANAGE_STORAGE, Settings.ACTION_INTERNAL_STORAGE_SETTINGS)) {
        try {
            return startActivity(Intent(action))
        } catch (
            // No todos los teléfonos traen el limpiador de Android: se prueba con la página de Almacenamiento.
            @Suppress("SwallowedException") _: ActivityNotFoundException,
        ) {
            continue
        }
    }
}

/** Android deja de escribir un poco antes de llegar a cero (en ext4, los últimos 16 MB que dice que hay no se pueden usar). */
private const val FULL_BELOW_BYTES = 50_000_000L
