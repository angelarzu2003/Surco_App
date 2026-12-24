package dev.angel.sonora.feature.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.Mood
import dev.angel.sonora.core.domain.model.Playlist
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalCanStream
import dev.angel.sonora.core.ui.actions.LocalDownloadedOnly
import dev.angel.sonora.core.ui.actions.LocalPendingUpdate
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.actions.LocalVideosEnabled
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.component.CollageArtwork
import dev.angel.sonora.core.ui.component.EmptyState
import dev.angel.sonora.core.ui.component.MediaCard
import dev.angel.sonora.core.ui.component.PreloadArtwork
import dev.angel.sonora.core.ui.component.PrimaryButton
import dev.angel.sonora.core.ui.component.SectionHeader
import dev.angel.sonora.core.ui.component.SkeletonFeed
import dev.angel.sonora.core.ui.component.SurcoTitle
import dev.angel.sonora.core.ui.component.TrackRow
import dev.angel.sonora.core.ui.flight.CoverKey
import dev.angel.sonora.core.ui.flight.travellingCover
import dev.angel.sonora.core.ui.format.artistOrUnknown
import dev.angel.sonora.core.ui.format.mixTitle
import dev.angel.sonora.core.ui.format.songCount
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.glass.fadeUnderTopBar
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.core.ui.tour.LocalTourGuide
import dev.angel.sonora.core.ui.tour.ScrollToTourSpot
import dev.angel.sonora.core.ui.tour.TourSpot
import dev.angel.sonora.feature.home.R as HomeR
import dev.angel.sonora.feature.home.recap.RecapCard
import dev.angel.sonora.feature.home.recap.YearStory
import java.time.LocalDate

@Composable
fun HomeRoute(
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPlaylist: (PlaylistId) -> Unit,
    onOpenOnboarding: () -> Unit,
    onOpenRecap: () -> Unit,
    onOpenVideos: () -> Unit = {},
    onOpenPlayer: () -> Unit = {},
    viewModel: HomeViewModel = hiltViewModel(),
    resume: ResumeViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    val allLanguages by viewModel.allLanguages.collectAsStateWithLifecycle()
    var picking by rememberSaveable { mutableStateOf(false) }
    if (picking) {
        val chosen by viewModel.chosenLanguages.collectAsStateWithLifecycle()
        LanguagePicker(allLanguages, chosen, onToggle = viewModel::toggleLanguage, onDismiss = { picking = false })
    }
    HomeScreen(
        state = state,
        refreshing = refreshing,
        onRefresh = viewModel::refresh,
        onOpenSearch = onOpenSearch,
        onOpenSettings = onOpenSettings,
        onOpenPlaylist = onOpenPlaylist,
        onRescan = viewModel::rescan,
        onSelectMood = viewModel::selectMood,
        onSelectLanguage = viewModel::selectLanguage,
        onAddLanguage = {
            viewModel.loadAllLanguages()
            picking = true
        },
        onOpenOnboarding = onOpenOnboarding,
        onOpenRecap = onOpenRecap,
        onOpenVideos = onOpenVideos,
        resume = rememberResumeSlot(resume, onOpenPlayer),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: HomeUiState,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPlaylist: (PlaylistId) -> Unit,
    onRescan: () -> Unit,
    onSelectMood: (Mood) -> Unit = {},
    onSelectLanguage: (String) -> Unit = {},
    onAddLanguage: () -> Unit = {},
    onOpenOnboarding: () -> Unit = {},
    onOpenRecap: () -> Unit = {},
    onOpenVideos: () -> Unit = {},
    refreshing: Boolean = false,
    onRefresh: () -> Unit = {},
    resume: ResumeSlot = ResumeSlot(),
) {
    val videos = LocalVideosEnabled.current
    val pendingUpdate = LocalPendingUpdate.current
    if (!state.loading) TellTourGuide(state)
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            SonoraTopBar(
                title = { SurcoTitle(stringResource(HomeR.string.app_title)) },
                actions = {
                    // Versión nueva sin instalar: el botón queda a la vista aunque el cuadro se dejara para más tarde.
                    pendingUpdate?.let { pending ->
                        LiquidIconButton(
                            Icons.Rounded.SystemUpdate,
                            stringResource(R.string.update_button, pending.version),
                            onClick = pending.open,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (videos) LiquidIconButton(Icons.Rounded.OndemandVideo, stringResource(R.string.videos_title), onClick = onOpenVideos)
                    LiquidIconButton(Icons.Rounded.Search, stringResource(R.string.action_search), onClick = onOpenSearch)
                    LiquidIconButton(Icons.Rounded.Settings, stringResource(R.string.action_settings), onClick = onOpenSettings)
                },
            )
        },
    ) { padding ->
        when {
            state.loading -> SkeletonFeed(Modifier.padding(padding))

            state.isEmpty -> EmptyState(
                icon = Icons.Rounded.LibraryMusic,
                title = stringResource(HomeR.string.home_empty_title),
                message = stringResource(HomeR.string.home_empty_message),
                modifier = Modifier.padding(padding),
                action = {
                    if (state.scanning) {
                        CircularProgressIndicator()
                    } else {
                        PrimaryButton(onClick = onRescan) { Text(stringResource(R.string.action_rescan)) }
                    }
                },
            )

            // Deslizar hacia abajo: recomendaciones nuevas. El indicador baja bajo la barra (el contenido pasa por detrás).
            else -> {
                val pull = rememberPullToRefreshState()
                PullToRefreshBox(
                    isRefreshing = refreshing,
                    onRefresh = onRefresh,
                    state = pull,
                    indicator = {
                        PullToRefreshDefaults.Indicator(
                            state = pull,
                            isRefreshing = refreshing,
                            modifier = Modifier.align(Alignment.TopCenter).padding(top = padding.calculateTopPadding()),
                        )
                    },
                ) {
                    HomeContent(
                        state,
                        onOpenPlaylist,
                        HomeChipActions(onSelectMood, onSelectLanguage, onAddLanguage),
                        onOpenOnboarding,
                        onOpenRecap,
                        topPadding = padding.calculateTopPadding(),
                        resume = resume,
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeContent(
    state: HomeUiState,
    onOpenPlaylist: (PlaylistId) -> Unit,
    chips: HomeChipActions,
    onOpenOnboarding: () -> Unit,
    onOpenRecap: () -> Unit,
    topPadding: Dp,
    resume: ResumeSlot,
    modifier: Modifier = Modifier,
) {
    val actions = LocalTrackActions.current
    val list = rememberLazyListState()
    ReportResumeCard(list, resume.visible)
    ScrollToTourSpot(list, HOME_TOUR_KEYS)
    RewindAfterTour(list)
    val recs = state.recommendations
    // La próxima actualización (al deslizar) ya con sus portadas descargadas.
    PreloadArtwork(recs.upcoming.firstOrNull()?.tracks.orEmpty().mapNotNull { it.artworkUri }.take(PRELOAD_NEXT_ARTWORK), Dimens.RowArtwork)
    // La lista pasa por debajo del encabezado y se desvanece al acercarse (sin el corte rectangular de antes).
    LazyColumn(
        modifier.fillMaxSize().fadeUnderTopBar(topPadding),
        state = list,
        contentPadding = PaddingValues(top = topPadding, bottom = LocalFloatingBarsPadding.current + 24.dp),
    ) {
        item(key = "moods") {
            HomeChips(state.mood?.mood, state.language?.code, state.languages, chips.onMood, chips.onLanguage, chips.onAddLanguage)
        }
        resume.song?.let { song ->
            item(key = RESUME_KEY) {
                AnimatedVisibility(resume.visible, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                    ResumeCard(song, resume.progress, resume.onResume, resume.onOpen)
                }
            }
        }
        state.mood?.let { mood -> item(key = "mood_mix") { StationSection(mood.mix, stringResource(HomeR.string.mood_empty)) } }
        state.language?.let { language ->
            item(key = "language_mix") { StationSection(language.mix, stringResource(HomeR.string.home_language_empty)) }
        }
        if (recs.needsOnboarding) {
            item(key = "onboarding") { OnboardingCard(onOpenOnboarding) }
        }
        // "Selecciones rápidas": las canciones que más escuchas (tuyas, descargadas o en línea), para ponerlas sin buscarlas.
        if (state.quickPicks.isNotEmpty()) {
            item(key = QUICK_PICKS_KEY) {
                val picks = state.quickPicks.take(MAX_QUICK_PICKS)
                SectionHeader(stringResource(HomeR.string.home_quick_picks), action = { QuickPicksActions(picks) })
                QuickPicks(picks) { index -> actions.play(picks, index) }
            }
        }
        if (recs.fromPhone && recs.forYou != null) {
            item(key = "from_phone") {
                val byChoice = LocalDownloadedOnly.current
                Column {
                    Text(
                        text = stringResource(
                            if (byChoice) R.string.downloaded_only_notice else HomeR.string.home_recommendations_from_phone,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 4.dp),
                    )
                    if (byChoice) {
                        TextButton(onClick = actions::listenOnline, modifier = Modifier.padding(horizontal = 8.dp)) {
                            Text(stringResource(R.string.downloaded_only_turn_off))
                        }
                    }
                }
            }
        }
        // "Acceso rápido": listas para conocer música nueva según tus gustos.
        item(key = QUICK_ACCESS_KEY) { QuickAccessSection(recs) }
        recs.similarTo?.let { mix ->
            item(key = "similar") {
                SectionHeader(mixTitle(mix), action = { MixActions(mix.tracks) })
                TrackCarousel(mix.tracks) { index -> actions.playRecommended(mix.tracks, index) }
            }
        }
        if (state.listenAgain.isNotEmpty()) {
            // Ya hay escuchas: el resumen tiene algo que contar.
            item(key = RECAP_KEY) { RecapCard(onOpenRecap) }
            item(key = "listen_again") {
                SectionHeader(stringResource(HomeR.string.home_listen_again))
                TrackCarousel(state.listenAgain) { index -> actions.play(state.listenAgain, index) }
            }
        }
        recs.discoveries?.let { mix ->
            item(key = "discoveries") {
                SectionHeader(mixTitle(mix), action = { MixActions(mix.tracks) })
                TrackCarousel(mix.tracks) { index -> actions.playRecommended(mix.tracks, index) }
            }
        }
        // Solo con la IA de recomendaciones: artistas que no escuchas, cerca de tus gustos en su mapa (ADR 0035).
        recs.aiDiscoveries?.let { mix ->
            item(key = "ai_discoveries") {
                SectionHeader(mixTitle(mix), action = { MixActions(mix.tracks) })
                TrackCarousel(mix.tracks) { index -> actions.playRecommended(mix.tracks, index) }
            }
        }
        if (state.playlists.isNotEmpty()) {
            item(key = "playlists") {
                SectionHeader(stringResource(HomeR.string.home_your_playlists))
                PlaylistCarousel(state.playlists, onOpenPlaylist)
            }
        }
        if (state.recentlyAdded.isNotEmpty()) {
            item(key = "recently_added") {
                SectionHeader(stringResource(HomeR.string.home_recently_added))
                TrackCarousel(state.recentlyAdded) { index -> actions.play(state.recentlyAdded, index) }
            }
        }
    }
}

/** Lo nuevo de Inicio que hay para señalar en el paseo: recién instalada no hay canciones ni "Tu año". */
@Composable
private fun TellTourGuide(state: HomeUiState) {
    val guide = LocalTourGuide.current ?: return
    LaunchedEffect(guide, state) {
        guide.atHome = buildSet {
            if (state.quickPicks.take(MAX_QUICK_PICKS).any { !it.playableOffline }) add(TourSpot.QUICK_DOWNLOAD)
            if (discoveryLists(state.recommendations).isNotEmpty()) add(TourSpot.QUICK_ACCESS)
            if (state.listenAgain.isNotEmpty() && YearStory.inSeason(LocalDate.now())) add(TourSpot.YEAR)
        }
    }
}

/** El paseo bajó por Inicio para señalar cosas: al terminar se vuelve a ver desde arriba. */
@Composable
private fun RewindAfterTour(list: LazyListState) {
    val guide = LocalTourGuide.current ?: return
    if (!guide.rewindHome) return
    LaunchedEffect(guide, list) {
        list.scrollToItem(0)
        guide.rewindHome = false
    }
}

/**
 * Cuadrícula horizontal de 4 filas, como "Selecciones rápidas" de YouTube Music: cada columna ocupa casi todo el
 * ancho para que se asome la siguiente, y al deslizar se avanza de columna en columna.
 */
@Composable
internal fun QuickPicks(tracks: List<Track>, onPlay: (Int) -> Unit) {
    val actions = LocalTrackActions.current
    // Con letra grande (Accesibilidad → Tamaño de fuente) las filas crecen para que quepa el subtítulo.
    val textGrowth = LocalDensity.current.fontScale.coerceIn(1f, MAX_ROW_GROWTH)
    val columnWidth = (LocalWindowInfo.current.containerDpSize.width * QUICK_PICK_WIDTH_FRACTION).coerceAtMost(QUICK_PICK_MAX_WIDTH)
    val state = rememberLazyGridState()
    LazyHorizontalGrid(
        rows = GridCells.Fixed(QUICK_PICK_ROWS),
        state = state,
        flingBehavior = rememberSnapFlingBehavior(state, SnapPosition.Start),
        modifier = Modifier.height(QUICK_PICK_ROW_HEIGHT * textGrowth * QUICK_PICK_ROWS),
    ) {
        itemsIndexed(tracks, key = { _, track -> track.id.value }) { index, track ->
            TrackRow(
                track = track,
                onClick = { onPlay(index) },
                onMoreClick = { actions.openMenu(track) },
                modifier = Modifier.width(columnWidth),
            )
        }
    }
}

@Composable
internal fun TrackCarousel(tracks: List<Track>, onPlay: (Int) -> Unit) {
    val canStream = LocalCanStream.current
    LazyRow(
        contentPadding = PaddingValues(horizontal = Dimens.ScreenPadding),
        horizontalArrangement = Arrangement.spacedBy(Dimens.ItemSpacing),
    ) {
        itemsIndexed(tracks, key = { _, track -> track.id.value }) { index, track ->
            MediaCard(
                title = track.title,
                subtitle = artistOrUnknown(track.artist),
                onClick = { onPlay(index) },
                // Sin red, lo que no está descargado se atenúa, igual que en las filas.
                modifier = Modifier.alpha(if (canStream || track.playableOffline) 1f else DIMMED_ALPHA),
            ) { artworkModifier ->
                Artwork(track.artworkUri, contentDescription = null, modifier = artworkModifier)
            }
        }
    }
}

@Composable
private fun PlaylistCarousel(playlists: List<Playlist>, onOpen: (PlaylistId) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = Dimens.ScreenPadding),
        horizontalArrangement = Arrangement.spacedBy(Dimens.ItemSpacing),
    ) {
        items(playlists, key = { it.id.value }) { playlist ->
            MediaCard(
                title = playlist.name,
                subtitle = songCount(playlist.trackCount),
                onClick = { onOpen(playlist.id) },
            ) { artworkModifier ->
                CollageArtwork(
                    playlist.artwork,
                    contentDescription = null,
                    modifier = artworkModifier
                        .travellingCover(CoverKey.playlist(playlist.id.value), playlist.artwork, MaterialTheme.shapes.small),
                )
            }
        }
    }
}

private const val QUICK_PICKS_KEY = "quick_picks"
private const val QUICK_ACCESS_KEY = "quick_access"
private const val RECAP_KEY = "recap"
private val HOME_TOUR_KEYS = mapOf(
    TourSpot.QUICK_DOWNLOAD to QUICK_PICKS_KEY,
    TourSpot.QUICK_ACCESS to QUICK_ACCESS_KEY,
    TourSpot.YEAR to RECAP_KEY,
)

private const val QUICK_PICK_ROWS = 4

/** Portadas de la próxima actualización de Inicio que se bajan por adelantado (unas 3 columnas). */
private const val PRELOAD_NEXT_ARTWORK = 12
private val QUICK_PICK_ROW_HEIGHT = 64.dp
private const val MAX_ROW_GROWTH = 1.7f
private const val QUICK_PICK_WIDTH_FRACTION = 0.88f
private val QUICK_PICK_MAX_WIDTH = 420.dp
private const val MAX_QUICK_PICKS = 20

private const val DIMMED_ALPHA = 0.38f

/** Lo que hacen los chips de arriba de Inicio: estado de ánimo, idioma y "+ Idioma". */
internal class HomeChipActions(val onMood: (Mood) -> Unit, val onLanguage: (String) -> Unit, val onAddLanguage: () -> Unit)
