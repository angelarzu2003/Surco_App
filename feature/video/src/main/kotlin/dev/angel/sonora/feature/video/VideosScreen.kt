package dev.angel.sonora.feature.video

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.VideoLinks
import dev.angel.sonora.core.domain.model.VideoPick
import dev.angel.sonora.core.domain.model.VideoTopic
import dev.angel.sonora.core.domain.model.WatchedVideo
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.EmptyState
import dev.angel.sonora.core.ui.component.SecondaryButton
import dev.angel.sonora.core.ui.format.formatDuration
import dev.angel.sonora.core.ui.format.joinSubtitle
import dev.angel.sonora.core.ui.glass.GlassChipGroup
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.glass.TopBarTitle
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.video.R as VideoR

/** La pestaña Videos: buscar YouTube y, mientras no se busca nada, lo que se recomienda según lo que se ha buscado. */
@Composable
internal fun VideosRoute(
    onOpenSettings: () -> Unit,
    onOpenHistory: () -> Unit,
    viewModel: VideosViewModel = hiltViewModel(),
    player: VideoSessionViewModel = hiltViewModel(),
) {
    val search by viewModel.state.collectAsStateWithLifecycle()
    val feed by viewModel.feed.collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    val playing by player.session.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val open: (String) -> Unit = {
        focus.clearFocus()
        VideoActivity.open(context, it)
    }
    BackHandler(enabled = search.query.isNotEmpty(), onBack = viewModel::clearSearch)
    BackHandler(enabled = search.query.isEmpty() && feed?.selected != null) { viewModel.select(null) }
    VideosScreen(
        search = search,
        feed = feed,
        refreshing = refreshing,
        playing = playing.opened,
        actions = VideosActions(
            settings = onOpenSettings,
            history = onOpenHistory,
            query = viewModel::setQuery,
            // Un enlace abre el video directamente; un nombre busca.
            search = {
                val link = VideoLinks.videoId(viewModel.state.value.query)
                if (link == null) {
                    viewModel.search()
                } else {
                    viewModel.clearSearch()
                    open(link)
                }
            },
            searchFor = viewModel::search,
            loadMore = viewModel::loadMore,
            select = viewModel::select,
            refresh = viewModel::refresh,
            open = open,
        ),
    )
}

/** Lo que se puede hacer en la pestaña. */
internal class VideosActions(
    val settings: () -> Unit = {},
    val history: () -> Unit = {},
    val query: (String) -> Unit = {},
    val search: () -> Unit = {},
    val searchFor: (String) -> Unit = {},
    val loadMore: () -> Unit = {},
    val select: (VideoTopic?) -> Unit = {},
    val refresh: () -> Unit = {},
    val open: (String) -> Unit = {},
)

/** [playing]: el video que ya está abierto (se ve en chiquito): no se ofrece seguirlo. */
@Composable
internal fun VideosScreen(
    search: VideoSearchState,
    feed: VideoFeedState?,
    actions: VideosActions,
    refreshing: Boolean = false,
    playing: String? = null,
) {
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            SonoraTopBar(
                title = { TopBarTitle(stringResource(R.string.nav_videos), fontWeight = FontWeight.SemiBold) },
                actions = {
                    LiquidIconButton(Icons.Rounded.History, stringResource(VideoR.string.videos_history_title), onClick = actions.history)
                    LiquidIconButton(Icons.Rounded.Settings, stringResource(R.string.action_settings), onClick = actions.settings)
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            VideoSearchField(search.query, actions.query, actions.search)
            when {
                search.active -> VideoResults(search, actions.search, actions.loadMore, actions.open)

                feed == null -> Unit

                feed.searches.isEmpty() && feed.picks.isEmpty() && feed.resume == null -> EmptyState(
                    icon = Icons.Rounded.OndemandVideo,
                    title = stringResource(VideoR.string.videos_empty_title),
                    message = stringResource(VideoR.string.videos_feed_empty),
                )

                else -> PullToRefreshBox(isRefreshing = refreshing, onRefresh = actions.refresh) { Feed(feed, playing, actions) }
            }
        }
    }
}

/** Se ve la búsqueda (o lo que salió de ella) y no las recomendaciones. */
private val VideoSearchState.active: Boolean get() = searching || searchFailed || searched || results.isNotEmpty()

/** Los botones de lo buscado, el video a medias y las recomendaciones en grande (dos o más por fila con la pantalla acostada). */
@Composable
private fun Feed(feed: VideoFeedState, playing: String?, actions: VideosActions) {
    val grid = rememberLazyGridState()
    LaunchedEffect(feed.selected?.key) { grid.scrollToItem(0) }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(CARD_WIDTH),
        state = grid,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = LocalFloatingBarsPadding.current + 24.dp),
    ) {
        if (feed.searches.isNotEmpty()) {
            item(key = "searches", span = { GridItemSpan(maxLineSpan) }) {
                val forYou = stringResource(VideoR.string.videos_for_you)
                // null es "Para ti".
                GlassChipGroup(
                    options = listOf<VideoTopic?>(null) + feed.searches,
                    selected = feed.selected,
                    onSelect = actions.select,
                    label = { it?.label ?: forYou },
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            }
        }
        feed.resume?.takeIf { feed.selected == null && it.video.id != playing }?.let { watched ->
            item(key = "resume", span = { GridItemSpan(maxLineSpan) }) { ResumeVideo(watched, actions.open) }
        }
        items(feed.picks, key = { it.video.id }) { pick ->
            VideoCard(pick, showWhy = feed.selected == null) { actions.open(pick.video.id) }
        }
        feed.selected?.let { topic ->
            item(key = "more", span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().padding(Dimens.ScreenPadding), contentAlignment = Alignment.Center) {
                    SecondaryButton(onClick = { actions.searchFor(topic.label) }) {
                        Text(stringResource(VideoR.string.videos_search_more, topic.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun ResumeVideo(watched: WatchedVideo, onOpen: (String) -> Unit) = VideoRow(
    video = watched.video,
    onClick = { onOpen(watched.video.id) },
    progress = watched.progress,
    note = stringResource(VideoR.string.videos_resume, formatDuration(watched.positionMs)),
)

/** Un video recomendado, en grande: miniatura, por qué sale, título, canal y vistas. */
@Composable
private fun VideoCard(pick: VideoPick, showWhy: Boolean, onClick: () -> Unit) {
    val video = pick.video
    Column(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        VideoThumbnail(video, Modifier.fillMaxWidth().padding(bottom = 6.dp), shape = RoundedCornerShape(16.dp))
        if (showWhy) {
            val why = when (pick.because.kind) {
                VideoTopic.Kind.SEARCH -> VideoR.string.videos_because_searched
                VideoTopic.Kind.OPENED -> VideoR.string.videos_because_opened
            }
            Text(
                stringResource(why, pick.because.label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(video.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            joinSubtitle(video.channel, video.views?.let { viewsText(it) }),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private val CARD_WIDTH = 320.dp
