package dev.angel.sonora.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.angel.sonora.R
import dev.angel.sonora.core.domain.repository.AppUpdate
import dev.angel.sonora.core.domain.repository.UpdateProgress
import dev.angel.sonora.core.ui.R as UiR
import dev.angel.sonora.core.ui.actions.withTouch
import dev.angel.sonora.update.ExtraChanges
import dev.angel.sonora.update.InstalledNotes
import dev.angel.sonora.update.VersionChanges

/**
 * Versión nueva publicada: el mosaico de sus cambios y el botón para actualizar. Al tocarlo, abajo se ve la descarga y la
 * instalación; al terminar, Android cierra la app y vuelve a abrirla actualizada. A quien no tiene la IA de
 * recomendaciones se le ofrecen 3 opciones (ADR 0035): sin modelo, con el modelo ligero (se baja con Wi-Fi al abrir la
 * versión nueva) o hacerlo después. Una obligatoria no se puede dejar para después.
 */
@Composable
internal fun UpdateScreen(
    update: AppUpdate,
    progress: UpdateProgress,
    onUpdate: () -> Unit,
    onDismiss: () -> Unit,
    offerIa: Boolean = false,
    onUpdateWithIa: () -> Unit = onUpdate,
) {
    val changes = remember(update.notes) { VersionChanges.of(update.notes) }
    val busy = progress is UpdateProgress.Downloading || progress == UpdateProgress.Installing
    val later = onDismiss.takeUnless { update.required }
    BackHandler { later?.invoke() }
    ChangesMosaic(
        version = update.version,
        subtitle = stringResource(R.string.changes_from, InstalledNotes.version),
        changes = changes,
        onClose = later,
        more = { if (offerIa) IaTile() },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (update.required) StatusText(stringResource(UiR.string.update_required))
            UpdateStatus(progress)
            val laterText = stringResource(if (offerIa) R.string.update_do_later else UiR.string.update_later)
            Buttons(stacked = offerIa) { fill ->
                if (offerIa) {
                    WhitePill(stringResource(R.string.update_without_ia), onUpdate, fill, enabled = !busy)
                    ClearPill(stringResource(R.string.update_with_ia_light), onUpdateWithIa, fill, enabled = !busy)
                    later?.let { ClearPill(laterText, it, fill) }
                } else {
                    WhitePill(stringResource(UiR.string.update_open), onUpdate, fill, enabled = !busy)
                    later?.let { ClearPill(laterText, it) }
                }
            }
        }
    }
}

/** Los cambios de la versión que ya se tiene: desde Ajustes o la primera vez que se abre ([opensTour]: al cerrarlos sigue el recorrido). */
@Composable
internal fun InstalledChangesScreen(onClose: () -> Unit, opensTour: Boolean = false) {
    val context = LocalContext.current
    val changes = remember { InstalledNotes.read(context) }
    BackHandler(onBack = onClose)
    val next: @Composable () -> Unit = {
        WhitePill(stringResource(R.string.changes_continue), withTouch(action = onClose), Modifier.fillMaxWidth())
    }
    ChangesMosaic(InstalledNotes.version, stringResource(R.string.changes_installed), changes, onClose, footer = next.takeIf { opensTour })
}

/** Uno al lado del otro, o apilados ([stacked]) si no caben: tres botones, o la letra muy grande. */
@Composable
private fun Buttons(stacked: Boolean, buttons: @Composable (Modifier) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val room = maxWidth / LocalDensity.current.fontScale
        if (room < if (stacked) ROW_OF_THREE else ROW_OF_TWO) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { buttons(Modifier.fillMaxWidth()) }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { buttons(Modifier.weight(1f)) }
        }
    }
}

/** Qué es "el modelo ligero" de los botones. */
@Composable
private fun IaTile() = ExtraTile(ExtraChanges(stringResource(R.string.ia_offer_title), listOf(stringResource(R.string.update_ia_hint))))

@Composable
private fun UpdateStatus(progress: UpdateProgress) {
    when (progress) {
        is UpdateProgress.Downloading -> {
            StatusText(stringResource(UiR.string.update_downloading, progress.percent))
            LinearProgressIndicator({ progress.percent / PERCENT }, Modifier.fillMaxWidth(), color = INK, trackColor = TRACK)
        }

        UpdateProgress.Installing -> {
            StatusText(stringResource(UiR.string.update_installing))
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = INK, trackColor = TRACK)
        }

        UpdateProgress.NeedsPermission -> StatusText(stringResource(UiR.string.update_permission))

        UpdateProgress.Failed -> StatusText(stringResource(UiR.string.update_failed))

        UpdateProgress.Idle -> Unit
    }
}

@Composable
private fun StatusText(text: String) = Text(
    text,
    style = MaterialTheme.typography.titleSmall,
    color = INK,
    textAlign = TextAlign.Center,
    modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
)

private const val PERCENT = 100f
private val TRACK = INK.copy(alpha = 0.28f)
private val ROW_OF_TWO = 300.dp
private val ROW_OF_THREE = 540.dp
