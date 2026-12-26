package dev.angel.sonora.feature.search

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.QualityOption
import dev.angel.sonora.core.domain.streaming.VersionDownload
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.component.EmptyState
import dev.angel.sonora.core.ui.component.SkeletonTrackList
import dev.angel.sonora.core.ui.component.VersionDownloadStatus
import dev.angel.sonora.core.ui.format.formatKhz
import dev.angel.sonora.core.ui.format.formatMegabytes
import dev.angel.sonora.core.ui.format.joinSubtitle
import dev.angel.sonora.core.ui.format.qualityLevelLabel
import dev.angel.sonora.core.ui.glass.LiquidButton
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.glass.TopBarTitle
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.search.R as SearchR

/**
 * "Buscar canción y opciones de calidad" del plan: todas las versiones encontradas, la mejor arriba y resaltada,
 * cada una con DESCARGAR (y luego cómo va) y su peso en letra chica. Tocar una fila reproduce una vista previa, excepto FLAC
 * propio: tocarlo inicia su descarga.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QualityOptionsRoute(onBack: () -> Unit, viewModel: QualityOptionsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val versions by viewModel.versions.collectAsStateWithLifecycle()
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            SonoraTopBar(
                title = {
                    Column {
                        TopBarTitle(stringResource(SearchR.string.options_title))
                        Text(
                            joinSubtitle(state.title, state.artist),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    LiquidIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), onClick = onBack)
                },
            )
        },
    ) { padding ->
        val options = state.flacOptions + state.options.orEmpty()
        when (state.options) {
            null -> Column(Modifier.fillMaxSize().padding(padding)) {
                Text(
                    stringResource(SearchR.string.options_searching),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                )
                SkeletonTrackList(rows = 4)
            }

            else -> Column(Modifier.fillMaxSize().padding(padding)) {
                if (options.isEmpty()) {
                    EmptyState(
                        icon = Icons.Rounded.SearchOff,
                        title = stringResource(SearchR.string.options_title),
                        message = stringResource(if (state.offline) SearchR.string.options_offline else SearchR.string.options_empty),
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                } else {
                    val list = rememberLazyListState()
                    // El FLAC entra arriba: que se vea llegar aunque la lista esté más abajo.
                    LaunchedEffect(state.flacOptions.isNotEmpty()) { if (state.flacOptions.isNotEmpty()) list.animateScrollToItem(0) }
                    LazyColumn(
                        Modifier.weight(1f).fillMaxWidth(),
                        state = list,
                        contentPadding = PaddingValues(
                            start = Dimens.ScreenPadding,
                            end = Dimens.ScreenPadding,
                            bottom = 16.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (state.offline) {
                            item {
                                Text(
                                    stringResource(SearchR.string.options_offline),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (state.searching) {
                            item(key = "searching") {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        stringResource(SearchR.string.options_searching),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    LinearProgressIndicator(Modifier.fillMaxWidth())
                                }
                            }
                        }
                        itemsIndexed(options, key = { index, o -> "$index-${o.candidate.url}" }) { index, option ->
                            OptionRow(option, versions[option], best = index == 0)
                        }
                    }
                }
                FlacSearchFooter(state, versions, viewModel::searchFlac, viewModel::watchFlac)
            }
        }
    }
}

@Composable
private fun FlacSearchFooter(
    state: QualityOptionsUiState,
    versions: Map<QualityOption, VersionDownload>,
    onSearch: () -> Unit,
    onWatch: (Boolean) -> Unit,
) {
    val status = state.flacSearchStatus
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Dimens.ScreenPadding)
            .padding(bottom = LocalFloatingBarsPadding.current + 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when (status) {
            FlacSearchStatus.NOT_FOUND -> NoFlacOptions(state, versions[state.bestOnline], onWatch)

            FlacSearchStatus.FAILED -> Text(
                stringResource(
                    if (state.flacFailedOnWifi) SearchR.string.options_flac_failed_wifi else SearchR.string.options_flac_failed,
                ),
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
            )

            else -> Unit
        }
        if (status != FlacSearchStatus.FOUND && status != FlacSearchStatus.NOT_FOUND) {
            LiquidButton(
                onClick = onSearch,
                modifier = Modifier.fillMaxWidth(),
                enabled = status != FlacSearchStatus.SEARCHING && !state.offline,
            ) {
                if (status == FlacSearchStatus.SEARCHING) {
                    CircularProgressIndicator(
                        modifier = Modifier.padding(end = 4.dp),
                        strokeWidth = 2.dp,
                    )
                }
                Text(
                    stringResource(
                        if (status == FlacSearchStatus.SEARCHING) {
                            SearchR.string.options_flac_searching
                        } else {
                            SearchR.string.options_search_flac
                        },
                    ),
                )
            }
        }
    }
}

/** Sin FLAC: bajar lo mejor que sí hay ([version]: cómo va) y, si se quiere, un aviso para cuando salga. */
@Composable
private fun NoFlacOptions(state: QualityOptionsUiState, version: VersionDownload?, onWatch: (Boolean) -> Unit) {
    val actions = LocalTrackActions.current
    val context = LocalContext.current
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val best = state.bestOnline
    val format = best?.let { formatLine(it) }
    Text(
        if (format == null) {
            stringResource(SearchR.string.options_flac_not_found)
        } else {
            stringResource(SearchR.string.options_flac_not_found_best, format)
        },
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
    best?.remote?.let { remote ->
        DownloadButton(
            version = version,
            label = stringResource(SearchR.string.options_flac_download_best, format.orEmpty()),
            modifier = Modifier.fillMaxWidth(),
            onClick = { actions.downloadOption(remote, best.candidate) },
        )
    }
    LiquidButton(
        onClick = {
            val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (!state.watchingFlac && !granted) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            onWatch(!state.watchingFlac)
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Icon(
            if (state.watchingFlac) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
            contentDescription = null,
        )
        Text(stringResource(if (state.watchingFlac) SearchR.string.options_flac_watching else SearchR.string.options_flac_watch))
    }
}

/** El botón de bajar o, si ya se pidió, cómo va. Si no se logró, se dice y se puede pedir otra vez. */
@Composable
private fun DownloadButton(version: VersionDownload?, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    if (version != null) VersionDownloadStatus(version, modifier)
    if (version == null || version == VersionDownload.Failed) {
        LiquidButton(onClick = onClick, modifier = modifier) {
            Icon(Icons.Rounded.Download, contentDescription = null)
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun OptionRow(option: QualityOption, version: VersionDownload?, best: Boolean) {
    val actions = LocalTrackActions.current
    val candidate = option.candidate
    // Un FLAC de internet no se puede escuchar antes de bajarlo: tocar la fila lo descarga (una sola vez) y luego lo toca.
    val onlyDownloads = option.remote?.source == TrackSource.OWNED_FLAC && version != VersionDownload.Done
    val requested = version != null && version != VersionDownload.Failed
    val shape = RoundedCornerShape(Dimens.GlassCorner / 2)
    val tint = MaterialTheme.colorScheme.onBackground
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (best) MaterialTheme.colorScheme.primary.copy(alpha = BEST_ALPHA) else tint.copy(alpha = CARD_ALPHA))
            .border(
                BORDER,
                if (best) MaterialTheme.colorScheme.primary.copy(alpha = BEST_BORDER_ALPHA) else tint.copy(alpha = BORDER_ALPHA),
                shape,
            )
            .clickable(enabled = option.remote != null && !(onlyDownloads && requested), role = Role.Button) {
                option.remote?.let { remote ->
                    if (onlyDownloads) actions.downloadOption(remote, candidate) else actions.playRemote(listOf(remote))
                }
            }
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (best) {
                Text(
                    stringResource(SearchR.string.options_best),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(formatLine(option), style = MaterialTheme.typography.titleMedium)
            Text(
                joinSubtitle(
                    qualityLevelLabel(candidate.quality),
                    stringResource(if (option.remote != null) SearchR.string.options_online else SearchR.string.options_on_phone),
                    option.title.takeIf { option.remote != null },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                // Un concierto dice dónde fue: en una línea se cortaba y parecía la versión de estudio.
                maxLines = if (option.remote?.live == true) LIVE_LINES else 1,
                overflow = TextOverflow.Ellipsis,
            )
            // LDAC/LHDC no son archivos: es cómo viaja el audio a los audífonos. Una fuente sin pérdida los aprovecha.
            if (candidate.codec.isLossless) {
                Text(
                    stringResource(SearchR.string.options_ldac),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
        }
        val remote = option.remote
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (remote != null) {
                DownloadButton(version, stringResource(R.string.action_download).uppercase()) {
                    actions.downloadOption(remote, candidate)
                }
            }
            option.sizeBytes?.let { bytes ->
                Box(Modifier.padding(top = 4.dp)) {
                    Text(
                        stringResource(
                            if (option.sizeEstimated) SearchR.string.options_size_estimated else SearchR.string.options_size,
                            formatMegabytes(bytes),
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** "FLAC · 24-bit / 96 kHz" o "Opus · 160 kbps". */
@Composable
private fun formatLine(option: QualityOption): String {
    val c = option.candidate
    val codec = c.codec.displayName.ifEmpty { c.mimeType.orEmpty() }
    val bits = c.bitDepth
    val rate = c.sampleRateHz
    val detail = when {
        c.codec.isLossless && bits != null && rate != null -> stringResource(R.string.quality_bits_rate, bits, formatKhz(rate))
        c.bitrateKbps != null -> stringResource(R.string.quality_kbps, c.bitrateKbps!!)
        else -> null
    }
    return joinSubtitle(codec, detail.takeIf { c.quality != QualityLevel.UNKNOWN || it != null })
}

private const val LIVE_LINES = 4
private const val BEST_ALPHA = 0.10f
private const val CARD_ALPHA = 0.05f
private const val BEST_BORDER_ALPHA = 0.5f
private const val BORDER_ALPHA = 0.08f
private val BORDER = 0.5.dp
