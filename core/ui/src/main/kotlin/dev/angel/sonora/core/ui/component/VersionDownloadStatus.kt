package dev.angel.sonora.core.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.domain.streaming.VersionDownload
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.theme.Dimens
import kotlin.math.roundToInt

/**
 * Cómo va la descarga de una versión ("En espera", "42 %", "Descargada"), en el lugar del botón de bajarla: el botón se
 * quedaba igual y parecía que no había hecho nada.
 */
@Composable
fun VersionDownloadStatus(version: VersionDownload, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val tint = when (version) {
        VersionDownload.Done -> colors.primary
        VersionDownload.Failed -> colors.error
        else -> colors.onSurfaceVariant
    }
    Row(
        modifier = modifier.heightIn(min = Dimens.MinTouchTarget),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusIcon(version, tint)
        Text(statusText(version), style = MaterialTheme.typography.labelLarge, color = tint)
    }
}

@Composable
private fun StatusIcon(version: VersionDownload, tint: Color) {
    val progress = (version as? VersionDownload.Running)?.progress
    val icon = when (version) {
        VersionDownload.Waiting -> Icons.Rounded.Schedule
        VersionDownload.Done -> Icons.Rounded.Check
        VersionDownload.Failed -> Icons.Rounded.ErrorOutline
        is VersionDownload.Running -> null
    }
    when {
        icon != null -> Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(ICON_SIZE))
        progress != null -> CircularProgressIndicator(progress = { progress }, modifier = Modifier.size(ICON_SIZE), strokeWidth = STROKE)
        else -> CircularProgressIndicator(modifier = Modifier.size(ICON_SIZE), strokeWidth = STROKE)
    }
}

@Composable
private fun statusText(version: VersionDownload): String = when (version) {
    VersionDownload.Waiting -> stringResource(R.string.version_waiting)

    VersionDownload.Done -> stringResource(R.string.version_done)

    VersionDownload.Failed -> stringResource(R.string.version_failed)

    is VersionDownload.Running ->
        version.progress?.let { stringResource(R.string.version_progress, (it * PERCENT).roundToInt()) }
            ?: stringResource(R.string.download_running)
}

private val ICON_SIZE = 18.dp
private val STROKE = 2.dp
private const val PERCENT = 100
