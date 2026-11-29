package dev.angel.sonora.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.angel.sonora.R as AppR
import dev.angel.sonora.core.domain.repository.AppUpdate
import dev.angel.sonora.core.domain.repository.UpdateProgress
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.SonoraDialog
import dev.angel.sonora.update.UpdateNotes

/** Tope del texto: unas notas largas se leen deslizando dentro del cuadro y el botón sigue a la vista. */
private val NOTES_MAX_HEIGHT = 300.dp

/**
 * Versión nueva publicada: sus mejoras y el botón para actualizar. Al tocarlo, el mismo cuadro muestra la descarga y la
 * instalación; al terminar, Android cierra la app y vuelve a abrirla actualizada. A quien no tiene la IA de
 * recomendaciones se le ofrecen 3 opciones (ADR 0035): sin modelo, con el modelo ligero (se baja con Wi-Fi al abrir la
 * versión nueva) o hacerlo después.
 */
@Composable
internal fun UpdateDialog(
    update: AppUpdate,
    progress: UpdateProgress,
    onUpdate: () -> Unit,
    onDismiss: () -> Unit,
    offerIa: Boolean = false,
    onUpdateWithIa: () -> Unit = onUpdate,
) {
    val notes = remember(update.notes) { UpdateNotes.forDialog(update.notes) }
    val busy = progress is UpdateProgress.Downloading || progress == UpdateProgress.Installing
    SonoraDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.update_available, update.version)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.heightIn(max = NOTES_MAX_HEIGHT).verticalScroll(rememberScrollState())) {
                    Text(notes.ifEmpty { stringResource(R.string.update_hint) })
                }
                if (update.required) Text(stringResource(R.string.update_required), color = MaterialTheme.colorScheme.error)
                if (offerIa && !busy) Text(stringResource(AppR.string.update_ia_hint), style = MaterialTheme.typography.bodySmall)
                UpdateStatus(progress)
            }
        },
        confirmButton = {
            if (offerIa) {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = onUpdate, enabled = !busy) { Text(stringResource(AppR.string.update_without_ia)) }
                    TextButton(onClick = onUpdateWithIa, enabled = !busy) { Text(stringResource(AppR.string.update_with_ia_light)) }
                    if (!update.required) TextButton(onClick = onDismiss) { Text(stringResource(AppR.string.update_do_later)) }
                }
            } else {
                TextButton(onClick = onUpdate, enabled = !busy) { Text(stringResource(R.string.update_open)) }
            }
        },
        // Una obligatoria no se puede dejar para después; si no, "Más tarde" la deja en el botón de Inicio.
        dismissButton = if (update.required || offerIa) {
            null
        } else {
            { TextButton(onClick = onDismiss) { Text(stringResource(R.string.update_later)) } }
        },
    )
}

@Composable
private fun UpdateStatus(progress: UpdateProgress) {
    when (progress) {
        is UpdateProgress.Downloading -> Column(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.update_downloading, progress.percent), style = MaterialTheme.typography.labelLarge)
            LinearProgressIndicator(progress = { progress.percent / PERCENT }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
        }

        UpdateProgress.Installing -> Column(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.update_installing), style = MaterialTheme.typography.labelLarge)
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
        }

        UpdateProgress.NeedsPermission -> Text(stringResource(R.string.update_permission), color = MaterialTheme.colorScheme.primary)

        UpdateProgress.Failed -> Text(stringResource(R.string.update_failed), color = MaterialTheme.colorScheme.error)

        UpdateProgress.Idle -> Unit
    }
}

private const val PERCENT = 100f
