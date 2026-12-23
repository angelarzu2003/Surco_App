package dev.angel.sonora.feature.explore

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.ExploreGenre
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalDownloadedOnly
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.component.EmptyState
import dev.angel.sonora.core.ui.component.PrimaryButton
import dev.angel.sonora.core.ui.component.RemoteTrackRow
import dev.angel.sonora.core.ui.component.SectionHeader
import dev.angel.sonora.core.ui.component.SkeletonTrackList
import dev.angel.sonora.core.ui.format.genreLabel
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.glass.TopBarTitle
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.explore.R as ExploreR

@Composable
fun ExploreRoute(
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenGenre: (ExploreGenre) -> Unit,
    onBack: (() -> Unit)?,
    viewModel: ExploreViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ExploreScreen(state, onOpenSearch, onOpenSettings, onOpenGenre, onBack, onRetry = viewModel::retry)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExploreScreen(
    state: ExploreUiState,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenGenre: (ExploreGenre) -> Unit,
    onBack: (() -> Unit)?,
    onRetry: () -> Unit,
) {
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            SonoraTopBar(
                title = {
                    TopBarTitle(
                        state.genre?.let {
                            genreLabel(it)
                        } ?: stringResource(R.string.nav_explore),
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                navigationIcon = {
                    onBack?.let {
                        LiquidIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), onClick = it)
                    }
                },
                actions = {
                    LiquidIconButton(Icons.Rounded.Search, stringResource(R.string.action_search), onClick = onOpenSearch)
                    if (onBack == null) {
                        LiquidIconButton(Icons.Rounded.Settings, stringResource(R.string.action_settings), onClick = onOpenSettings)
                    }
                },
            )
        },
    ) { padding ->
        val sources = state.sources
        when {
            sources == null -> SkeletonTrackList(Modifier.padding(padding))

            state.offline && LocalDownloadedOnly.current -> {
                val actions = LocalTrackActions.current
                EmptyState(
                    icon = Icons.Rounded.CloudOff,
                    title = stringResource(R.string.nav_explore),
                    message = stringResource(R.string.downloaded_only_notice),
                    modifier = Modifier.padding(padding),
                    action = {
                        PrimaryButton(onClick = actions::listenOnline) { Text(stringResource(R.string.downloaded_only_turn_off)) }
                    },
                )
            }

            state.offline -> EmptyState(
                icon = Icons.Rounded.CloudOff,
                title = stringResource(R.string.nav_explore),
                message = stringResource(ExploreR.string.explore_offline),
                modifier = Modifier.padding(padding),
            )

            sources.isEmpty() -> EmptyState(
                icon = Icons.Rounded.CloudOff,
                title = stringResource(R.string.nav_explore),
                message = stringResource(ExploreR.string.explore_no_sources),
                modifier = Modifier.padding(padding),
            )

            else -> ExploreContent(state, onOpenGenre, onRetry, Modifier.padding(padding))
        }
    }
}

@Composable
private fun ExploreContent(state: ExploreUiState, onOpenGenre: (ExploreGenre) -> Unit, onRetry: () -> Unit, modifier: Modifier) {
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalFloatingBarsPadding.current + 24.dp)) {
        if (state.genre == null) {
            item(key = "genres") {
                SectionHeader(stringResource(ExploreR.string.explore_genres))
                GenreGrid(onOpenGenre)
            }
        }
        // Un solo "Tendencias" para todo: de qué catálogo viene cada canción no se muestra.
        if (state.sections.isNotEmpty()) item(key = "h_trending") { SectionHeader(stringResource(ExploreR.string.explore_trending)) }
        state.sections.forEach { trendingSection(it, onRetry) }
    }
}

private fun LazyListScope.trendingSection(section: TrendingSection, onRetry: () -> Unit) {
    when (val state = section.state) {
        SectionState.Loading -> item(key = "l_${section.source.key}") {
            SkeletonTrackList(rows = 4)
        }

        SectionState.Failed -> item(key = "f_${section.source.key}") {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(ExploreR.string.explore_error),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
            }
        }

        is SectionState.Ready -> itemsIndexed(state.tracks, key = { _, t -> "t_${t.source.key}_${t.sourceId}" }) { index, track ->
            val actions = LocalTrackActions.current
            RemoteTrackRow(
                track = track,
                onClick = { actions.playRemote(state.tracks, index) },
                onMoreClick = { actions.openRemoteMenu(track) },
            )
        }
    }
}

/** Tarjetas de color suave, dos por fila, como "Géneros y estados de ánimo" de YouTube Music. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GenreGrid(onOpenGenre: (ExploreGenre) -> Unit) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPadding),
        horizontalArrangement = Arrangement.spacedBy(GRID_GAP),
        verticalArrangement = Arrangement.spacedBy(GRID_GAP),
        maxItemsInEachRow = GENRE_COLUMNS,
    ) {
        ExploreGenre.entries.forEach { genre ->
            val color = genreColor(genre)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(GENRE_CARD_HEIGHT)
                    .clip(RoundedCornerShape(Dimens.GlassCorner / 2))
                    .background(Brush.linearGradient(listOf(color.copy(alpha = CARD_ALPHA_START), color.copy(alpha = CARD_ALPHA_END))))
                    .clickable(role = Role.Button) { onOpenGenre(genre) }
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(genreLabel(genre), style = MaterialTheme.typography.titleMedium, color = Color.White)
            }
        }
    }
}

/** Un tono por género, repartido en el círculo cromático para que las tarjetas se distingan. */
private fun genreColor(genre: ExploreGenre): Color =
    Color.hsv(hue = (genre.ordinal * HUE_STEP) % FULL_CIRCLE, saturation = CARD_SATURATION, value = CARD_VALUE)

private const val GENRE_COLUMNS = 2
private const val HUE_STEP = 47f
private const val FULL_CIRCLE = 360f
private const val CARD_SATURATION = 0.55f
private const val CARD_VALUE = 0.65f
private const val CARD_ALPHA_START = 0.95f
private const val CARD_ALPHA_END = 0.55f
private val GENRE_CARD_HEIGHT = 64.dp
private val GRID_GAP = 10.dp
