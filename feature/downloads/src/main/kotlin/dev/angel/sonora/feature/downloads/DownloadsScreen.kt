package dev.angel.sonora.feature.downloads

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.Download
import dev.angel.sonora.core.domain.model.DownloadState
import dev.angel.sonora.core.domain.model.DownloadStorage
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.component.EmptyState
import dev.angel.sonora.core.ui.component.TrackRow
import dev.angel.sonora.core.ui.format.formatMegabytes
import dev.angel.sonora.core.ui.format.formatStorage
import dev.angel.sonora.core.ui.format.joinSubtitle
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.glass.TopBarTitle
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.downloads.R as DownloadsR

const val DOWNLOADS_ROUTE = "downloads"

@Composable
fun DownloadsRoute(onOpenSearch: () -> Unit, onOpenSettings: () -> Unit, viewModel: DownloadsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    DownloadsScreen(state, onOpenSearch, onOpenSettings)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(state: DownloadsUiState, onOpenSearch: () -> Unit, onOpenSettings: () -> Unit) {
    val actions = LocalTrackActions.current
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            SonoraTopBar(
                title = { TopBarTitle(stringResource(R.string.nav_downloads), fontWeight = FontWeight.SemiBold) },
                actions = {
                    if (state.playable.isNotEmpty()) {
                        LiquidIconButton(Icons.Rounded.Shuffle, stringResource(R.string.action_shuffle), onClick = {
                            actions.play(state.playable.map { it.track }, shuffle = true)
                        })
                    }
                    LiquidIconButton(Icons.Rounded.Search, stringResource(R.string.action_search), onClick = onOpenSearch)
                    LiquidIconButton(Icons.Rounded.Settings, stringResource(R.string.action_settings), onClick = onOpenSettings)
                },
            )
        },
    ) { padding ->
        val items = state.items
        when {
            items == null -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) { CircularProgressIndicator() }

            items.isEmpty() -> EmptyState(
                icon = Icons.Rounded.DownloadDone,
                title = stringResource(R.string.nav_downloads),
                message = stringResource(DownloadsR.string.downloads_empty),
                modifier = Modifier.padding(padding),
            )

            else -> LazyColumn(
                Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(bottom = LocalFloatingBarsPadding.current + 24.dp),
            ) {
                state.storage?.let { storage -> item(key = "storage") { StorageSummary(storage) } }
                items(items, key = { it.track.id.value }) { download ->
                    val playable = state.playable
                    TrackRow(
                        track = download.track,
                        onClick = {
                            val index = playable.indexOfFirst { it.track.id == download.track.id }
                            if (index >= 0) actions.play(playable.map { it.track }, index)
                        },
                        onMoreClick = { actions.openMenu(download.track) },
                        trailing = { DownloadStatus(download) },
                    )
                }
            }
        }
    }
}

/** Cuánto ocupan las descargas (y su límite) y cuánto queda libre; en rojo si queda poco. */
@Composable
private fun StorageSummary(storage: DownloadStorage) {
    val used = formatStorage(storage.usedBytes)
    val free = formatStorage(storage.freeBytes)
    val limit = storage.limitBytes
    val text = if (limit == null) {
        stringResource(DownloadsR.string.downloads_storage, used, free)
    } else {
        stringResource(DownloadsR.string.downloads_storage_limit, used, formatStorage(limit), free)
    }
    Column(Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp)) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (limit != null) {
            LinearProgressIndicator(
                progress = { (storage.usedBytes.toFloat() / limit).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )
        }
        if (storage.lowSpace) {
            Text(
                stringResource(DownloadsR.string.downloads_low_space, formatStorage(storage.reserveBytes)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/** Progreso circular mientras baja; tamaño cuando terminó; ícono de error si falló. */
@Composable
private fun DownloadStatus(download: Download) {
    when (download.state) {
        DownloadState.QUEUED, DownloadState.RUNNING -> {
            val label = stringResource(
                if (download.state ==
                    DownloadState.QUEUED
                ) {
                    DownloadsR.string.download_queued
                } else {
                    R.string.download_running
                },
            )
            val progress = download.progress
            val modifier = Modifier.size(22.dp).semantics { contentDescription = label }
            if (progress == null) {
                CircularProgressIndicator(modifier, strokeWidth = 2.dp)
            } else {
                CircularProgressIndicator(progress = { progress }, modifier = modifier, strokeWidth = 2.dp)
            }
        }

        DownloadState.DONE -> Text(
            text = stringResource(R.string.download_size, formatMegabytes(download.downloadedBytes)),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        DownloadState.FAILED -> Icon(
            Icons.Rounded.ErrorOutline,
            contentDescription = joinSubtitle(stringResource(DownloadsR.string.download_failed), download.error),
            tint = MaterialTheme.colorScheme.error,
        )
    }
}
