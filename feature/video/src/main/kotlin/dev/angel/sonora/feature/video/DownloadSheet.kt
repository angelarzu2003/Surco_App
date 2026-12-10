package dev.angel.sonora.feature.video

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.domain.model.VideoAudio
import dev.angel.sonora.core.domain.model.VideoDetails
import dev.angel.sonora.core.ui.component.SonoraSheet
import dev.angel.sonora.core.ui.format.formatGigabytes
import dev.angel.sonora.core.ui.format.joinSubtitle
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.engine.video.download.DownloadOption
import dev.angel.sonora.engine.video.download.VideoCodecSupport
import dev.angel.sonora.engine.video.download.VideoDownloadOptions
import dev.angel.sonora.feature.video.R

/**
 * "Descargar": cada calidad en su formato más liviano (AV1, VP9 o H.264) y lo que pesa, siempre en GB: exacto si
 * YouTube lo dio; si no, "hasta" (calculado con el pico).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DownloadSheet(details: VideoDetails, listening: VideoAudio?, onDownload: (DownloadOption) -> Unit, onDismiss: () -> Unit) {
    val options = remember(details, listening) { VideoDownloadOptions.options(details, listening, VideoCodecSupport.av1Downloads) }
    SonoraSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                stringResource(R.string.videos_download_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp),
            )
            Text(
                stringResource(R.string.videos_download_where),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Dimens.ScreenPadding),
            )
            if (options.isEmpty()) {
                Text(
                    stringResource(R.string.videos_download_none),
                    modifier = Modifier.padding(Dimens.ScreenPadding),
                )
            }
            options.forEach { option ->
                ListItem(
                    headlineContent = { Text(option.video.label) },
                    supportingContent = {
                        Text(
                            joinSubtitle(
                                codecName(option.video.codec) + " · " + if (option.webm) "WebM" else "MP4",
                                option.sizeBytes?.let { size ->
                                    val gigabytes = formatGigabytes(size)
                                    if (option.exactSize) gigabytes else stringResource(R.string.videos_download_size_max, gigabytes)
                                },
                                option.audio.language,
                            ),
                        )
                    },
                    leadingContent = { Icon(Icons.Rounded.Download, contentDescription = null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { onDownload(option) },
                )
            }
        }
    }
}
