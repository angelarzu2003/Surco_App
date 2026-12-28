package dev.angel.sonora.feature.video

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.SectionHeader
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.glass.TopBarTitle
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.video.R as VideoR

/** El historial de Videos: los descargados, lo que se ha buscado y lo que se ha visto. Todo se puede quitar. */
@Composable
internal fun VideoHistoryRoute(onBack: () -> Unit, onOpenDownloaded: () -> Unit, viewModel: VideosViewModel = hiltViewModel()) {
    val feed by viewModel.feed.collectAsStateWithLifecycle()
    val watched by viewModel.watched.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val searches = feed?.searches.orEmpty()
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            SonoraTopBar(
                title = { TopBarTitle(stringResource(VideoR.string.videos_history_title), fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    LiquidIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), onClick = onBack)
                },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = LocalFloatingBarsPadding.current + 24.dp),
        ) {
            item(key = "downloaded") {
                ListItem(
                    headlineContent = { Text(stringResource(VideoR.string.videos_downloaded)) },
                    leadingContent = { Icon(Icons.Rounded.VideoLibrary, contentDescription = null) },
                    trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable(onClick = onOpenDownloaded),
                )
            }
            if (searches.isEmpty() && watched.isEmpty()) {
                item(key = "empty") {
                    Text(
                        stringResource(VideoR.string.videos_history_empty),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(Dimens.ScreenPadding),
                    )
                }
            }
            if (searches.isNotEmpty()) {
                item(key = "h_searches") {
                    SectionHeader(stringResource(VideoR.string.videos_searches)) { ClearButton(viewModel::clearSearches) }
                }
                items(searches, key = { it.key }) { topic ->
                    ListItem(
                        headlineContent = { Text(topic.label) },
                        leadingContent = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingContent = {
                            IconButton(onClick = { viewModel.forget(topic) }) {
                                Icon(Icons.Rounded.Close, stringResource(VideoR.string.videos_search_remove, topic.label))
                            }
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
            }
            if (watched.isNotEmpty()) {
                item(key = "h_watched") {
                    SectionHeader(stringResource(VideoR.string.videos_watched)) { ClearButton(viewModel::clearHistory) }
                }
                items(watched, key = { "h_${it.video.id}" }) { entry ->
                    VideoRow(
                        video = entry.video,
                        onClick = { VideoActivity.open(context, entry.video.id) },
                        progress = entry.progress,
                        onRemove = { viewModel.removeFromHistory(entry.video.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ClearButton(onClick: () -> Unit) = TextButton(onClick = onClick) { Text(stringResource(VideoR.string.videos_history_clear)) }
