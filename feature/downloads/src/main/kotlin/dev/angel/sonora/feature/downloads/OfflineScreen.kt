package dev.angel.sonora.feature.downloads

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.streaming.DownloadActivity
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.SectionHeader
import dev.angel.sonora.core.ui.format.formatStorage
import dev.angel.sonora.core.ui.format.joinSubtitle
import dev.angel.sonora.core.ui.format.songCount
import dev.angel.sonora.core.ui.glass.GlassCard
import dev.angel.sonora.core.ui.glass.LiquidButton
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.glass.TopBarTitle
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.core.ui.tour.ScrollToTourSpot
import dev.angel.sonora.core.ui.tour.TourSpot
import dev.angel.sonora.core.ui.tour.tourSpot
import dev.angel.sonora.feature.downloads.R as DownloadsR

/**
 * Pestaña "Sin conexión" (antes "Descargas", que solo listaba lo bajado): deja lista tu música para cuando no hay
 * internet. Arriba, cuánto hay listo y cuánto ocupa; luego interruptores para mantener descargado solo lo que más
 * escuchas, tus Me gusta y tus listas (se bajan solas; ver OfflineKeeper). La lista de descargas, con el borrado de
 * varias a la vez, quedó en "Descargadas".
 */
@Composable
fun OfflineRoute(
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenVideos: () -> Unit,
    viewModel: OfflineViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val videos by viewModel.videos.collectAsStateWithLifecycle()
    OfflineScreen(
        state = state,
        videos = videos,
        actions = OfflineActions(
            search = onOpenSearch,
            settings = onOpenSettings,
            downloads = onOpenDownloads,
            videos = onOpenVideos,
            keepTopPlayed = viewModel::keepTopPlayed,
            keepLiked = viewModel::keepLiked,
            keepPlaylist = viewModel::keepPlaylist,
            keepWhileCharging = viewModel::keepWhileCharging,
            retryFailed = viewModel::retryFailed,
        ),
    )
}

/** Lo que se puede hacer desde la pestaña. */
class OfflineActions(
    val search: () -> Unit,
    val settings: () -> Unit,
    val downloads: () -> Unit,
    val videos: () -> Unit,
    val keepTopPlayed: (Boolean) -> Unit,
    val keepLiked: (Boolean) -> Unit,
    val keepPlaylist: (Long, Boolean) -> Unit,
    val keepWhileCharging: (Boolean) -> Unit = {},
    val retryFailed: () -> Unit = {},
)

/** [videos]: cuántos videos hay descargados; null = no se usan los videos y la fila no sale. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineScreen(state: OfflineUiState, actions: OfflineActions, videos: Int? = null) {
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            SonoraTopBar(
                title = { TopBarTitle(stringResource(R.string.nav_downloads), fontWeight = FontWeight.SemiBold) },
                actions = {
                    LiquidIconButton(Icons.Rounded.Search, stringResource(R.string.action_search), onClick = actions.search)
                    LiquidIconButton(Icons.Rounded.Settings, stringResource(R.string.action_settings), onClick = actions.settings)
                },
            )
        },
    ) { padding ->
        // Lo primero llega en unos milisegundos: sin ruedita, que solo se asomaba un instante durante la animación de
        // cambio de pestaña y hacía saltar la pantalla.
        if (state.loading) return@Scaffold
        val keep = state.streaming
        val list = rememberLazyListState()
        ScrollToTourSpot(list, OFFLINE_TOUR_KEYS)
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            state = list,
            contentPadding = PaddingValues(bottom = LocalFloatingBarsPadding.current + 24.dp),
        ) {
            item(key = "ready") { ReadyCard(state, actions.retryFailed) }
            item(key = "downloads") {
                ListItem(
                    headlineContent = { Text(stringResource(DownloadsR.string.offline_downloaded)) },
                    supportingContent = { Text(joinSubtitle(songCount(state.ready), formatStorage(state.readyBytes)).orEmpty()) },
                    leadingContent = { Icon(Icons.Rounded.DownloadDone, contentDescription = null) },
                    trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable(onClick = actions.downloads),
                )
            }
            if (videos != null) {
                item(key = "videos") {
                    ListItem(
                        headlineContent = { Text(stringResource(DownloadsR.string.offline_videos)) },
                        supportingContent = { Text(pluralStringResource(DownloadsR.plurals.offline_videos_count, videos, videos)) },
                        leadingContent = { Icon(Icons.Rounded.VideoLibrary, contentDescription = null) },
                        trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable(onClick = actions.videos),
                    )
                }
            }
            item(key = "h_keep") { SectionHeader(stringResource(DownloadsR.string.offline_keep_title)) }
            item(key = "keep_hint") {
                val hint = if (keep.downloadOnWifiOnly) {
                    DownloadsR.string.offline_keep_hint_wifi
                } else {
                    DownloadsR.string.offline_keep_hint_any
                }
                Text(
                    stringResource(hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 4.dp),
                )
            }
            item(key = "keep_top") {
                KeepRow(
                    icon = Icons.AutoMirrored.Rounded.TrendingUp,
                    title = stringResource(DownloadsR.string.offline_keep_top, OFFLINE_TOP),
                    description = stringResource(DownloadsR.string.offline_keep_top_desc),
                    checked = keep.keepTopPlayed,
                    onChange = actions.keepTopPlayed,
                )
            }
            item(key = "keep_liked") {
                KeepRow(
                    icon = Icons.Rounded.Favorite,
                    title = stringResource(DownloadsR.string.offline_keep_liked),
                    description = songCount(state.likedCount),
                    checked = keep.keepLiked,
                    onChange = actions.keepLiked,
                )
            }
            item(key = KEEP_CHARGING_KEY) {
                KeepRow(
                    icon = Icons.Rounded.BatteryChargingFull,
                    title = stringResource(DownloadsR.string.offline_keep_charging),
                    description = stringResource(DownloadsR.string.offline_keep_charging_desc),
                    checked = keep.keepWhileCharging,
                    onChange = actions.keepWhileCharging,
                    modifier = Modifier.tourSpot(TourSpot.KEEP_CHARGING),
                )
            }
            if (state.playlists.isNotEmpty()) {
                item(key = "h_lists") { SectionHeader(stringResource(R.string.library_playlists)) }
                items(state.playlists, key = { "p${it.id.value}" }) { playlist ->
                    KeepRow(
                        icon = Icons.AutoMirrored.Rounded.QueueMusic,
                        title = playlist.name,
                        description = songCount(playlist.trackCount),
                        checked = playlist.id.value in keep.keepPlaylists,
                        onChange = { actions.keepPlaylist(playlist.id.value, it) },
                    )
                }
            }
        }
    }
}

/** Cuánto hay listo para escuchar sin internet, lo que falta bajar y el espacio. */
@Composable
private fun ReadyCard(state: OfflineUiState, onRetry: () -> Unit) {
    GlassCard(Modifier.padding(vertical = 8.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                pluralStringResource(DownloadsR.plurals.offline_ready, state.ready, state.ready),
                style = MaterialTheme.typography.titleMedium,
            )
            if (state.pending > 0) PendingLines(state.pending, state.waiting)
            if (state.failed > 0) {
                Text(
                    pluralStringResource(DownloadsR.plurals.offline_failed, state.failed, state.failed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            state.storage?.let { storage ->
                val used = formatStorage(storage.usedBytes)
                Text(
                    stringResource(DownloadsR.string.downloads_storage, used, formatStorage(storage.freeBytes)),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (storage.lowSpace) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.failed > 0) {
                LiquidButton(onRetry, Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.action_retry)) }
            }
        }
    }
}

/** "Bajando…" solo si algo baja; si no, qué se espera (antes decía "Bajando" durante horas sin cargador y parecía trabado). */
@Composable
private fun PendingLines(pending: Int, waiting: DownloadActivity?) {
    val title = if (waiting == null) DownloadsR.plurals.offline_pending else DownloadsR.plurals.offline_waiting
    Text(
        pluralStringResource(title, pending, pending),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.primary,
    )
    if (waiting == null) return
    val reason = when {
        waiting.needsWifi && waiting.needsCharger -> DownloadsR.string.offline_waiting_wifi_charger
        waiting.needsCharger -> DownloadsR.string.offline_waiting_charger
        waiting.needsWifi -> DownloadsR.string.offline_waiting_wifi
        else -> DownloadsR.string.offline_waiting_network
    }
    Text(
        stringResource(reason),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun KeepRow(
    icon: ImageVector,
    title: String,
    description: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(description) },
        leadingContent = { Icon(icon, contentDescription = null) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = modifier.clickable(role = Role.Switch) { onChange(!checked) },
    )
}

/** "Tus 50 más escuchadas" (lo mismo que mantiene OfflineKeeper). */
private const val OFFLINE_TOP = 50

private const val KEEP_CHARGING_KEY = "keep_charging"
private val OFFLINE_TOUR_KEYS = mapOf(TourSpot.KEEP_CHARGING to KEEP_CHARGING_KEY)
