package dev.angel.sonora.feature.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.domain.recommendation.IaRelease
import dev.angel.sonora.core.domain.recommendation.IaVariant
import dev.angel.sonora.core.domain.repository.AppUpdate
import dev.angel.sonora.core.domain.repository.UpdateProgress
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalPendingUpdate
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.settings.R as SettingsR

/**
 * Arriba de Ajustes y a la vista: hay una versión nueva de Surco o de un modelo de IA que ya tienes. La de Surco se
 * instala desde aquí; la del modelo es opcional y lleva a ver sus mejoras.
 */
@Composable
internal fun PendingUpdateCard(
    update: AppUpdate?,
    progress: UpdateProgress,
    iaUpdates: List<IaRelease>,
    onInstall: () -> Unit,
    onOpenIa: () -> Unit,
) {
    if (update == null && iaUpdates.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp)
            .background(colors.primaryContainer, RoundedCornerShape(Dimens.GlassCorner))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = colors.onPrimaryContainer, modifier = Modifier.size(32.dp))
            Text(
                stringResource(SettingsR.string.pending_update_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = colors.onPrimaryContainer,
            )
        }
        update?.let { available ->
            Text(
                stringResource(R.string.update_available, available.version) + "\n" + progressText(progress),
                color = colors.onPrimaryContainer,
            )
            val busy = progress is UpdateProgress.Downloading || progress == UpdateProgress.Installing
            Button(onClick = onInstall, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.update_button, available.version))
            }
            // El mismo aviso que sale al abrir la app, con todos los cambios.
            LocalPendingUpdate.current?.let { pending ->
                CardButton(stringResource(SettingsR.string.pending_update_changes), pending.open)
            }
        }
        iaUpdates.forEach { release ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = colors.onPrimaryContainer)
                Text(
                    stringResource(
                        SettingsR.string.pending_update_ia,
                        stringResource(if (release.variant == IaVariant.LIGHT) SettingsR.string.ia_light else SettingsR.string.ia_full),
                        release.version,
                    ),
                    color = colors.onPrimaryContainer,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (iaUpdates.isNotEmpty()) {
            CardButton(stringResource(SettingsR.string.pending_update_ia_open), onOpenIa)
        }
    }
}

/** Con la letra y el borde de la tarjeta: los colores de siempre no se leen sobre su fondo. */
@Composable
private fun CardButton(text: String, onClick: () -> Unit) {
    val color = MaterialTheme.colorScheme.onPrimaryContainer
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = color),
        border = BorderStroke(1.dp, color.copy(alpha = BORDER_ALPHA)),
    ) { Text(text) }
}

private const val BORDER_ALPHA = 0.6f

@Composable
private fun progressText(progress: UpdateProgress): String = when (progress) {
    is UpdateProgress.Downloading -> stringResource(R.string.update_downloading, progress.percent)
    UpdateProgress.NeedsPermission -> stringResource(R.string.update_permission)
    UpdateProgress.Installing -> stringResource(R.string.update_installing)
    UpdateProgress.Failed -> stringResource(R.string.update_failed)
    UpdateProgress.Idle -> stringResource(R.string.update_hint)
}
