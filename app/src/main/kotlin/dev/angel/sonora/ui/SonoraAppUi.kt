package dev.angel.sonora.ui

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.angel.sonora.core.domain.model.PlayOrigin
import dev.angel.sonora.core.domain.model.RecommendationReason
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.SharedMusic
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.VideoLinks
import dev.angel.sonora.core.domain.repository.AppUpdate
import dev.angel.sonora.core.domain.repository.ArtworkLookup
import dev.angel.sonora.core.domain.repository.UpdateProgress
import dev.angel.sonora.core.domain.streaming.OnlineArtist
import dev.angel.sonora.core.domain.streaming.WatchedSong
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalCanStream
import dev.angel.sonora.core.ui.actions.LocalDownloadedOnly
import dev.angel.sonora.core.ui.actions.LocalMessenger
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.actions.LocalVideosEnabled
import dev.angel.sonora.core.ui.actions.MenuAction
import dev.angel.sonora.core.ui.actions.Messenger
import dev.angel.sonora.core.ui.actions.TrackActions
import dev.angel.sonora.core.ui.flight.CoverTravel
import dev.angel.sonora.core.ui.flight.LocalArtworkFlight
import dev.angel.sonora.core.ui.flight.LocalCoverTravel
import dev.angel.sonora.core.ui.flight.TravellingCover
import dev.angel.sonora.core.ui.glass.AmbientBackground
import dev.angel.sonora.core.ui.glass.GlassDefaults
import dev.angel.sonora.core.ui.glass.GlassWeight
import dev.angel.sonora.core.ui.glass.LocalBackdrop
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.glass.interactionStates
import dev.angel.sonora.core.ui.glass.liquidGlass
import dev.angel.sonora.core.ui.navigation.SCREEN_FADE_MS
import dev.angel.sonora.core.ui.performance.LocalEcoMode
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.crash.AppDiagnostics
import dev.angel.sonora.crash.CrashReportDialog
import dev.angel.sonora.feature.downloads.DOWNLOADED_LIST_ROUTE
import dev.angel.sonora.feature.downloads.DOWNLOADS_ROUTE
import dev.angel.sonora.feature.downloads.downloadsScreen
import dev.angel.sonora.feature.explore.EXPLORE_ROUTE
import dev.angel.sonora.feature.explore.exploreScreens
import dev.angel.sonora.feature.explore.navigateToGenre
import dev.angel.sonora.feature.home.HOME_ROUTE
import dev.angel.sonora.feature.home.YEAR_STORY_ROUTE
import dev.angel.sonora.feature.home.homeScreen
import dev.angel.sonora.feature.home.navigateToRecap
import dev.angel.sonora.feature.home.navigateToTasteOnboarding
import dev.angel.sonora.feature.home.navigateToYearStory
import dev.angel.sonora.feature.library.CollectionType
import dev.angel.sonora.feature.library.LIBRARY_ROUTE
import dev.angel.sonora.feature.library.libraryScreens
import dev.angel.sonora.feature.library.navigateToAlbum
import dev.angel.sonora.feature.library.navigateToArtist
import dev.angel.sonora.feature.library.navigateToCollection
import dev.angel.sonora.feature.player.ExpandablePlayer
import dev.angel.sonora.feature.player.FullPlayer
import dev.angel.sonora.feature.player.MiniPlayer
import dev.angel.sonora.feature.player.PlayerScrim
import dev.angel.sonora.feature.player.PlayerViewModel
import dev.angel.sonora.feature.player.PlayingQualitySheet
import dev.angel.sonora.feature.player.behindPlayer
import dev.angel.sonora.feature.player.miniPlayerFade
import dev.angel.sonora.feature.player.rememberPlayerSheetState
import dev.angel.sonora.feature.playlists.SaveToPlaylistSheet
import dev.angel.sonora.feature.playlists.navigateToPlaylist
import dev.angel.sonora.feature.playlists.playlistScreen
import dev.angel.sonora.feature.report.ReportTrail
import dev.angel.sonora.feature.report.Screen
import dev.angel.sonora.feature.report.navigateToReport
import dev.angel.sonora.feature.report.reportScreen
import dev.angel.sonora.feature.search.OnlineNavigation
import dev.angel.sonora.feature.search.SEARCH_ROUTE
import dev.angel.sonora.feature.search.navigateToOnlineAlbum
import dev.angel.sonora.feature.search.navigateToOnlineArtist
import dev.angel.sonora.feature.search.navigateToQualityOptions
import dev.angel.sonora.feature.search.searchScreen
import dev.angel.sonora.feature.settings.SETTINGS_ROUTE
import dev.angel.sonora.feature.settings.navigateToEqualizer
import dev.angel.sonora.feature.settings.navigateToFoldersSettings
import dev.angel.sonora.feature.settings.navigateToHeadphones
import dev.angel.sonora.feature.settings.navigateToIaAlgorithm
import dev.angel.sonora.feature.settings.navigateToLicenses
import dev.angel.sonora.feature.settings.navigateToPrivacy
import dev.angel.sonora.feature.settings.navigateToServiceStatus
import dev.angel.sonora.feature.settings.navigateToYourData
import dev.angel.sonora.feature.settings.settingsScreens
import dev.angel.sonora.feature.video.VideoActivity
import kotlin.math.sign
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private data class MenuRequest(val track: Track, val extras: List<MenuAction>)

/**
 * Inicio · Biblioteca · Sin conexión · Explorar: lo tuyo (lo del teléfono y lo descargado) junto a Inicio, y después lo
 * que se descubre en línea. Antes era Inicio · Explorar · Biblioteca · Sin conexión, como en el plan. El orden también
 * decide hacia qué lado se desliza la pantalla al cambiar de pestaña.
 */
private enum class TopLevel(val route: String, val label: Int, val selected: ImageVector, val unselected: ImageVector) {
    HOME(HOME_ROUTE, R.string.nav_home, Icons.Rounded.Home, Icons.Outlined.Home),
    LIBRARY(LIBRARY_ROUTE, R.string.nav_library, Icons.Rounded.LibraryMusic, Icons.Outlined.LibraryMusic),
    DOWNLOADS(DOWNLOADS_ROUTE, R.string.nav_downloads, Icons.Rounded.DownloadForOffline, Icons.Outlined.DownloadForOffline),
    EXPLORE(EXPLORE_ROUTE, R.string.nav_explore, Icons.Rounded.Explore, Icons.Outlined.Explore),
}

/**
 * El fondo sigue solo a la portada: aparte para que los cambios del reproductor (pausa, búfer, formato) no recompongan
 * toda la estructura de la app.
 */
@Composable
private fun AmbientLayer(player: PlayerViewModel) {
    val artwork by remember(player) { player.state.map { it.current?.artworkUri }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(null)
    AmbientBackground(artworkUri = artwork)
}

/** Estructura de la app: navegación, barra inferior con mini reproductor y reproductor a pantalla completa. */
@Composable
fun SonoraAppUi(
    sharedText: String? = null,
    onSharedHandled: () -> Unit = {},
    onShared: (String) -> Unit = {},
    update: AppUpdate? = null,
    updateProgress: UpdateProgress = UpdateProgress.Idle,
    onInstallUpdate: () -> Unit = {},
    onPostponeUpdate: (String) -> Unit = {},
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    // Hoja "Importar desde un enlace": null cerrada; "" para pegar el enlace; si no, el enlace compartido.
    var linkImport by rememberSaveable { mutableStateOf<String?>(null) }
    // Hoja "Elegir carátula" de una canción (menú ⋮ o el aviso de "no se encontró").
    var artworkPicker by remember { mutableStateOf<Track?>(null) }
    // Diálogo "Editar datos…" de una canción del teléfono.
    var editing by remember { mutableStateOf<Track?>(null) }
    val appScope = rememberCoroutineScope()
    var playerExpanded by rememberSaveable { mutableStateOf(false) }
    val menuRequest = remember { mutableStateOf<MenuRequest?>(null) }
    val saveRequest = remember { mutableStateOf<List<Track>?>(null) }
    val deleteRequest = remember { mutableStateOf<List<Track>?>(null) }

    val messenger = remember {
        object : Messenger {
            override fun show(message: String, actionLabel: String?, onAction: (suspend () -> Unit)?) {
                appScope.launch {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    val result = snackbarHostState.showSnackbar(message, actionLabel, duration = SnackbarDuration.Short)
                    if (result == SnackbarResult.ActionPerformed) onAction?.invoke()
                }
            }
        }
    }

    val actionsViewModel: TrackActionsViewModel = hiltViewModel()
    val trackActions = remember(actionsViewModel) {
        object : TrackActions {
            override fun play(tracks: List<Track>, startIndex: Int, shuffle: Boolean, from: String?) =
                actionsViewModel.play(tracks, startIndex, shuffle, from = from)

            override fun playRecommended(tracks: List<Track>, startIndex: Int, from: String?) =
                actionsViewModel.play(tracks, startIndex, shuffle = false, PlayOrigin.RECOMMENDATION, from)

            override fun startRadio(track: Track) = actionsViewModel.startRadio(track)

            override fun startArtistRadio(name: String) = actionsViewModel.startArtistRadio(name)

            override fun listenOnline() = actionsViewModel.listenOnline()

            override fun openArtist(name: String) {
                playerExpanded = false
                navController.navigateToOnlineArtist(OnlineArtist("", name))
            }

            override fun playAsRadio(track: Track, from: String?) = actionsViewModel.playAsRadio(track, from)

            override fun playNext(tracks: List<Track>) = actionsViewModel.playNext(tracks)
            override fun addToQueue(tracks: List<Track>) = actionsViewModel.addToQueue(tracks)
            override fun toggleLike(track: Track) = actionsViewModel.toggleLike(track)

            override fun saveToPlaylist(tracks: List<Track>) {
                saveRequest.value = tracks
            }

            override fun openMenu(track: Track, extraActions: List<MenuAction>) {
                menuRequest.value = MenuRequest(track, extraActions)
            }

            override fun playRemote(tracks: List<RemoteTrack>, startIndex: Int, from: String?) =
                actionsViewModel.playRemote(tracks, startIndex, from)

            override fun playRemoteAsRadio(track: RemoteTrack) =
                actionsViewModel.withSavedTrack(track) { saved -> actionsViewModel.playAsRadio(saved, null) }

            override fun openRemoteMenu(track: RemoteTrack) = actionsViewModel.withSavedTrack(track) { saved ->
                menuRequest.value = MenuRequest(saved, emptyList())
            }

            override fun download(tracks: List<Track>) = actionsViewModel.download(tracks)
            override fun removeDownload(track: Track) = actionsViewModel.removeDownload(track)
            override fun downloadOption(track: RemoteTrack, format: StreamCandidate) = actionsViewModel.downloadOption(track, format)

            override fun downloadMix(tracks: List<Track>?) = actionsViewModel.downloadMix(tracks)

            override fun deleteFromDevice(tracks: List<Track>) {
                deleteRequest.value = tracks.filter { !it.isRemote }.takeIf { it.isNotEmpty() }
            }
        }
    }
    val openQualityOptions: (Track) -> Unit = { track ->
        playerExpanded = false
        navController.navigateToQualityOptions(track)
    }

    val resources = LocalResources.current
    LaunchedEffect(actionsViewModel, resources) {
        actionsViewModel.events.collect { event ->
            val byChoice = event == ActionEvent.Unavailable && actionsViewModel.downloadedOnly.value
            val message = when (event) {
                ActionEvent.OpenFailed -> resources.getString(R.string.online_open_error)

                ActionEvent.Unavailable -> resources.getString(
                    if (byChoice) R.string.downloaded_only_unavailable else R.string.offline_unavailable,
                )

                is ActionEvent.DownloadStarted -> resources.getString(R.string.download_started, event.title)

                ActionEvent.DownloadRemoved -> resources.getString(R.string.download_removed)

                is ActionEvent.FormatKept -> resources.getString(R.string.download_format_kept, event.title)

                is ActionEvent.RadioStarted -> resources.getString(R.string.radio_started, event.title)

                ActionEvent.RadioEmpty -> resources.getString(R.string.radio_empty)

                is ActionEvent.ArtistBlocked -> resources.getString(R.string.artist_blocked, event.artist)

                is ActionEvent.Deleted -> resources.getQuantityString(R.plurals.deleted_from_device, event.count, event.count)

                ActionEvent.MixDownloadPreparing -> resources.getString(R.string.mix_download_preparing)

                is ActionEvent.MixDownloadQueued -> if (event.count == 0) {
                    resources.getString(R.string.mix_download_nothing)
                } else {
                    resources.getQuantityString(R.plurals.mix_download_queued, event.count, event.count)
                }

                is ActionEvent.Artwork -> when (event.result) {
                    ArtworkLookup.FOUND -> resources.getString(R.string.artwork_found, event.track.title)
                    ArtworkLookup.NOT_FOUND -> resources.getString(R.string.artwork_not_found, event.track.title)
                    ArtworkLookup.OFFLINE -> resources.getString(R.string.settings_find_artwork_offline)
                }
            }
            // Si no se encontró sola, se ofrece elegirla a mano.
            val notFound = (event as? ActionEvent.Artwork)?.takeIf { it.result == ArtworkLookup.NOT_FOUND }
            if (notFound != null) {
                messenger.show(message, resources.getString(R.string.artwork_picker_action)) { artworkPicker = notFound.track }
            } else if (byChoice) {
                messenger.show(message, resources.getString(R.string.downloaded_only_turn_off)) { actionsViewModel.listenOnline() }
            } else {
                messenger.show(message)
            }
        }
    }

    // Vidrio líquido: el contenido (y el fondo ambiental) es el "backdrop" que los controles flotantes refractan.
    val backdrop = rememberLayerBackdrop()
    val backgroundBackdrop = rememberLayerBackdrop()
    val playerViewModel: PlayerViewModel = hiltViewModel()
    NotificationPermissionOnPlay(playerViewModel)
    MusicAccessLost(playerViewModel)
    // Sin vidrio (Modo Eco, Android 11 o menos) la pantalla no se graba: es lo más caro de cada cuadro de desplazamiento.
    val liveGlass = GlassDefaults.liveGlass()
    val density = LocalDensity.current
    var floatingBarsHeight by remember { mutableStateOf(0.dp) }

    val canStream by actionsViewModel.canStream.collectAsStateWithLifecycle()
    val downloadedOnly by actionsViewModel.downloadedOnly.collectAsStateWithLifecycle()
    // Reproductor expandible guiado por el gesto (0 = mini, 1 = pantalla completa).
    val playerSheet = rememberPlayerSheetState(playerExpanded)
    val flight = rememberArtworkFlight(playerSheet)
    val covers = remember { CoverTravel() }
    val eco = LocalEcoMode.current
    LaunchedEffect(playerExpanded) { playerSheet.animateTo(playerExpanded) }
    LaunchedEffect(playerSheet.expanded) { playerExpanded = playerSheet.expanded }
    // "Reportar un problema" sabe por dónde anduviste (solo en memoria): cada pantalla y el reproductor abierto.
    DisposableEffect(navController) {
        val listener = NavController.OnDestinationChangedListener { _, destination, _ ->
            ReportTrail.visit(destination.route)
            // Solo la ruta ("library", "playlist/{id}"): sin los datos de lo que se abrió.
            AppDiagnostics.event("pantalla", destination.route.orEmpty())
        }
        navController.addOnDestinationChangedListener(listener)
        onDispose { navController.removeOnDestinationChangedListener(listener) }
    }
    LaunchedEffect(playerExpanded) {
        ReportTrail.visit(if (playerExpanded) Screen.PLAYER.prefix else navController.currentDestination?.route)
    }
    val whatsNew: WhatsNewViewModel = hiltViewModel()
    val tour by whatsNew.show.collectAsStateWithLifecycle()
    CompositionLocalProvider(
        LocalCanStream provides canStream,
        LocalDownloadedOnly provides downloadedOnly,
        LocalTrackActions provides trackActions,
        LocalMessenger provides messenger,
        LocalBackdrop provides backdrop.takeIf { liveGlass },
        LocalFloatingBarsPadding provides floatingBarsHeight,
        LocalArtworkFlight provides flight,
        LocalCoverTravel provides covers.takeUnless { eco },
    ) {
        Box(Modifier.fillMaxSize().then(if (tour) Modifier.clearAndSetSemantics {} else Modifier)) {
            // Con el reproductor abierto, TalkBack no debe leer la pantalla que quedó detrás.
            Box(
                Modifier
                    .fillMaxSize()
                    .behindPlayer(playerSheet)
                    .then(if (playerExpanded) Modifier.clearAndSetSemantics {} else Modifier),
            ) {
                Box(Modifier.fillMaxSize().then(if (liveGlass) Modifier.layerBackdrop(backdrop) else Modifier)) {
                    Box(Modifier.fillMaxSize().then(if (liveGlass) Modifier.layerBackdrop(backgroundBackdrop) else Modifier)) {
                        AmbientLayer(playerViewModel)
                    }
                    // Un control no puede refractar la capa de la que forma parte (el RenderThread entra en
                    // recursión infinita), así que el vidrio dentro de las pantallas solo refracta el fondo.
                    CompositionLocalProvider(LocalBackdrop provides backgroundBackdrop.takeIf { liveGlass }) {
                        SonoraNavHost(
                            navController,
                            Modifier.fillMaxSize(),
                            onImportLink = { linkImport = "" },
                            onOpenPlayer = { playerExpanded = true },
                            onOpenWhatsNew = whatsNew::open,
                        )
                        if (!eco) TravellingCover(covers)
                    }
                }

                // Mini reproductor y navegación flotan sobre el contenido, como píldoras de vidrio (salvo en la
                // historia de "Tu año en Surco", que ocupa toda la pantalla).
                val route = navController.currentBackStackEntryAsState().value?.destination?.route
                if (route?.startsWith(YEAR_STORY_ROUTE) != true) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .onSizeChanged { floatingBarsHeight = with(density) { it.height.toDp() } }
                            .navigationBarsPadding()
                            .padding(horizontal = Dimens.FloatingBarMargin)
                            .padding(bottom = Dimens.FloatingBarMargin),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MiniPlayer(
                            onExpand = { playerExpanded = true },
                            viewModel = playerViewModel,
                            sheet = playerSheet,
                            modifier = Modifier.miniPlayerFade(playerSheet),
                        )
                        GlassNavBar(navController)
                    }
                }

                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = floatingBarsHeight),
                )
            }

            PlayerScrim(playerSheet)
            ExpandablePlayer(
                state = playerSheet,
                collapsedHeight = floatingBarsHeight,
                collapsedInset = Dimens.FloatingBarMargin,
            ) {
                FullPlayer(
                    onCollapse = { playerExpanded = false },
                    viewModel = playerViewModel,
                    onOpenArtist = { name ->
                        playerExpanded = false
                        navController.navigateToOnlineArtist(OnlineArtist("", name))
                    },
                    onQualityOptions = openQualityOptions,
                    sheet = playerSheet,
                )
            }
            FlyingArtworkLayer(flight, playerViewModel)
        }

        var tagFix by remember { mutableStateOf<Track?>(null) }
        var playingQuality by remember { mutableStateOf(false) }
        if (playingQuality) {
            PlayingQualitySheet(playerViewModel, onFindBetter = openQualityOptions, onDismiss = { playingQuality = false })
        }
        menuRequest.value?.let { request ->
            val track = request.track
            val download by remember(track.id) { actionsViewModel.observeDownload(track) }.collectAsStateWithLifecycle(null)
            val reason by produceState<RecommendationReason?>(null, track.id) { value = actionsViewModel.reason(track) }
            val playing by playerViewModel.displayTrack.collectAsStateWithLifecycle()
            TrackMenuSheet(
                track = track,
                extraActions = request.extras,
                onDismiss = { menuRequest.value = null },
                onPlayNext = { trackActions.playNext(listOf(track)) },
                onAddToQueue = { trackActions.addToQueue(listOf(track)) },
                onSaveToPlaylist = { trackActions.saveToPlaylist(listOf(track)) },
                onToggleLike = { trackActions.toggleLike(track) },
                onGoToAlbum = track.albumId?.let { albumId ->
                    {
                        playerExpanded = false
                        navController.navigateToAlbum(albumId)
                    }
                },
                // El artista de una canción en línea no está en la biblioteca; su vista quedaría vacía.
                onGoToArtist = track.artist.takeIf { it.isNotEmpty() && !track.isRemote }?.let { artist ->
                    {
                        playerExpanded = false
                        navController.navigateToArtist(artist)
                    }
                },
                download = download,
                onDownload = { trackActions.download(listOf(track)) },
                onRemoveDownload = { trackActions.removeDownload(track) },
                onQualityOptions = { openQualityOptions(track) },
                onStartRadio = { trackActions.startRadio(track) },
                onPlayingQuality = if (playing?.id == track.id) ({ playingQuality = true }) else null,
                onFixTags = if (track.isRemote) null else ({ tagFix = track }),
                onFindArtwork = if (track.isRemote) null else ({ actionsViewModel.findArtwork(track) }),
                onPickArtwork = if (track.isRemote) null else ({ artworkPicker = track }),
                onEditInfo = if (track.isRemote) null else ({ editing = track }),
                onDeleteFromDevice = if (track.isRemote) null else ({ trackActions.deleteFromDevice(listOf(track)) }),
                onBlockArtist = track.artist.takeIf { it.isNotBlank() }?.let { artist -> { actionsViewModel.blockArtist(artist) } },
                reason = reason,
            )
        }
        tagFix?.let { TagFixSheet(it, onDismiss = { tagFix = null }) }
        editing?.let { track ->
            val savedText = stringResource(R.string.edit_track_saved)
            EditTrackDialog(
                track = track,
                onDismiss = { editing = null },
                onSaved = {
                    editing = null
                    messenger.show(savedText)
                },
            )
        }
        artworkPicker?.let { track ->
            val chosenText = stringResource(R.string.artwork_found, track.title)
            ArtworkPickerSheet(
                track = track,
                onDone = { chosen ->
                    artworkPicker = null
                    if (chosen) messenger.show(chosenText)
                },
            )
        }

        saveRequest.value?.let { tracks ->
            SaveToPlaylistSheet(tracks = tracks, onDismiss = { saveRequest.value = null })
        }

        deleteRequest.value?.let { tracks ->
            DeleteFromDevice(tracks) { deleted ->
                deleteRequest.value = null
                if (deleted) actionsViewModel.onDeletedFromDevice(tracks)
            }
        }

        // Los cuadros esperan a que termine el recorrido: son ventanas y saldrían encima de él.
        if (!tour) {
            FirstRun()
            CrashReportDialog(onReport = navController::navigateToReport)

            // Versión nueva publicada: el cuadro sigue abierto mientras descarga e instala; "Más tarde" la deja en el botón
            // de Inicio y en Ajustes hasta que se vuelva a abrir la app (ver PostponedUpdate). Una obligatoria no se pospone.
            val iaOffer: IaOfferViewModel = hiltViewModel()
            update?.let { available ->
                UpdateDialog(
                    update = available,
                    progress = updateProgress,
                    onUpdate = onInstallUpdate,
                    onDismiss = { if (!available.required) onPostponeUpdate(available.version) },
                    offerIa = iaOffer.offerWithUpdate,
                    onUpdateWithIa = {
                        iaOffer.updateWithLight()
                        onInstallUpdate()
                    },
                )
            }
            IaOfferDialog(iaOffer)
            BackgroundPlayDialog()
            CopiedShareOffer(onShared)
        }

        // Importar una lista por enlace: desde Biblioteca ("" = pegar el enlace) o compartida desde otra app.
        val context = LocalContext.current
        val videosEnabled = LocalVideosEnabled.current
        val sharedSong: SharedSongViewModel = hiltViewModel()
        val songMissing = stringResource(R.string.share_song_missing)
        LaunchedEffect(sharedText) {
            if (sharedText != null) {
                // Una sola canción (compartida desde otro Surco o desde YouTube Music) suena ya; varias son una lista.
                val song = SharedMusic.parse(sharedText)?.songs?.singleOrNull()
                // Con los videos activados, un enlace a un video (no a una lista ni de YouTube Music) se abre en el
                // reproductor de videos.
                val videoId = VideoLinks.videoId(sharedText)
                    ?.takeIf { videosEnabled && "list=" !in sharedText && MUSIC_HOST !in sharedText }
                val inFlac = WatchedSong.parse(sharedText)
                when {
                    // El aviso de "ya está en FLAC".
                    inFlac != null -> {
                        playerExpanded = false
                        navController.navigateToQualityOptions(inFlac)
                    }

                    videoId != null -> VideoActivity.open(context, videoId)

                    song != null -> sharedSong.open(song, onReady = {
                        trackActions.playAsRadio(it)
                    }, onMissing = { messenger.show(songMissing) })

                    else -> linkImport = sharedText
                }
                onSharedHandled()
            }
        }
        linkImport?.let { link ->
            LinkImportSheet(
                initialLink = link.ifBlank { null },
                onDismiss = { linkImport = null },
                onOpenPlaylist = { id ->
                    playerExpanded = false
                    navController.navigateToPlaylist(id)
                },
            )
        }

        // Al final: va encima de todo, también del reproductor.
        AnimatedVisibility(
            visible = tour,
            enter = if (eco) EnterTransition.None else fadeIn(tween(SCREEN_ANIMATION_MS)),
            exit = if (eco) ExitTransition.None else fadeOut(tween(SCREEN_ANIMATION_MS)),
        ) { WhatsNewTour(onDone = whatsNew::done) }
    }
}

@Composable
private fun SonoraNavHost(
    navController: NavHostController,
    modifier: Modifier,
    onImportLink: () -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenWhatsNew: () -> Unit,
) {
    val back: () -> Unit = { navController.popBackStack() }
    val openSearch: () -> Unit = { navController.navigate(SEARCH_ROUTE) { launchSingleTop = true } }
    val openSettings: () -> Unit = { navController.navigate(SETTINGS_ROUTE) { launchSingleTop = true } }
    val context = LocalContext.current
    val eco = LocalEcoMode.current

    NavHost(
        navController = navController,
        startDestination = HOME_ROUTE,
        modifier = modifier,
        // Modo Eco: las pantallas cambian al instante, sin dibujar dos a la vez durante la transición.
        enterTransition = { if (eco) EnterTransition.None else screenEnter(tabDirection()) },
        exitTransition = { if (eco) ExitTransition.None else screenExit(tabDirection()) },
        popEnterTransition = { if (eco) EnterTransition.None else slideInHorizontally(screenMotion()) { -it / BEHIND_SLIDE } },
        popExitTransition = { if (eco) ExitTransition.None else slideOutHorizontally(screenMotion()) { it / PUSH_SLIDE } },
    ) {
        homeScreen(
            onOpenSearch = openSearch,
            onOpenSettings = openSettings,
            onOpenPlaylist = navController::navigateToPlaylist,
            onOpenOnboarding = navController::navigateToTasteOnboarding,
            onOpenRecap = navController::navigateToRecap,
            onOpenYear = navController::navigateToYearStory,
            onOpenPlayer = onOpenPlayer,
            onBack = back,
            onOpenVideos = { VideoActivity.open(context) },
        )
        exploreScreens(
            onOpenSearch = openSearch,
            onOpenSettings = openSettings,
            onOpenGenre = navController::navigateToGenre,
            onBack = back,
        )
        downloadsScreen(
            onOpenSearch = openSearch,
            onOpenSettings = openSettings,
            onOpenDownloaded = { navController.navigate(DOWNLOADED_LIST_ROUTE) },
            onOpenVideos = { VideoActivity.openDownloaded(context) },
            onBack = back,
        )
        libraryScreens(
            onOpenSearch = openSearch,
            onOpenSettings = openSettings,
            onOpenPlaylist = navController::navigateToPlaylist,
            onOpenCollection = navController::navigateToCollection,
            onImportLink = onImportLink,
            onBack = back,
            onChooseFolders = navController::navigateToFoldersSettings,
        )
        searchScreen(
            onBack = back,
            onOpenAlbum = navController::navigateToAlbum,
            onOpenArtist = navController::navigateToArtist,
            onOpenPlaylist = navController::navigateToPlaylist,
            online = OnlineNavigation(navController::navigateToOnlineAlbum, navController::navigateToOnlineArtist),
        )
        playlistScreen(onBack = back)
        settingsScreens(
            onBack = back,
            onOpenServiceStatus = navController::navigateToServiceStatus,
            onOpenEqualizer = navController::navigateToEqualizer,
            onOpenHeadphones = navController::navigateToHeadphones,
            onOpenYourData = navController::navigateToYourData,
            onOpenLicenses = navController::navigateToLicenses,
            onChangeTaste = navController::navigateToTasteOnboarding,
            onOpenFolders = navController::navigateToFoldersSettings,
            onOpenPrivacy = navController::navigateToPrivacy,
            onOpenReport = navController::navigateToReport,
            onOpenIa = navController::navigateToIaAlgorithm,
            onOpenWhatsNew = onOpenWhatsNew,
        )
        reportScreen(onBack = back)
    }
}

/** Entre dos pestañas: 1 si la nueva está a la derecha, -1 a la izquierda; null si una es subpantalla. */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.tabDirection(): Int? {
    val routes = TopLevel.entries.map { it.route }
    val from = routes.indexOf(initialState.destination.route)
    val to = routes.indexOf(targetState.destination.route)
    return if (from >= 0 && to >= 0 && from != to) (to - from).sign else null
}

private fun <T> screenMotion() = tween<T>(SCREEN_ANIMATION_MS, easing = FastOutSlowInEasing)

/**
 * Otra pestaña entra desde su lado; una subpantalla, desde la derecha. Aquí solo va el deslizamiento: el desvanecido
 * lo pone cada destino (`screen` en core/ui) sin capa aparte.
 */
private fun screenEnter(direction: Int?): EnterTransition = slideInHorizontally(screenMotion()) { width ->
    if (direction != null) width / TAB_SLIDE * direction else width / PUSH_SLIDE
}

/** La pestaña anterior sale hacia el lado contrario; bajo una subpantalla, se corre un poco a la izquierda. */
private fun screenExit(direction: Int?): ExitTransition = slideOutHorizontally(screenMotion()) { width ->
    if (direction != null) -width / TAB_SLIDE * direction else -width / BEHIND_SLIDE
}

/**
 * Pestaña tocada: siempre abre su pantalla principal, nunca la subpantalla donde te quedaste (Ajustes, Calidad,
 * un álbum…). Se vacía la pila hasta Inicio sin guardar estados, así que tampoco "regresa" a lo de antes.
 */
private fun NavHostController.openTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id)
        launchSingleTop = true
    }
}

/**
 * Navegación inferior: cápsula de vidrio líquido flotante. La pestaña activa se marca con una burbuja
 * que se desliza con un resorte de una pestaña a otra, como en Liquid Glass.
 */
@Composable
private fun GlassNavBar(navController: NavHostController) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    val routeIndex = TopLevel.entries.indexOfFirst { item -> destination?.hierarchy?.any { it.route == item.route } == true }
    // Pestaña dueña de lo que se ve: Ajustes, Búsqueda o un álbum se abren encima y la burbuja se queda en ella.
    var ownerIndex by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(routeIndex) {
        if (routeIndex >= 0) ownerIndex = routeIndex
    }
    val selectedIndex = if (routeIndex >= 0) routeIndex else ownerIndex

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(Dimens.FloatingBarHeight)
            .liquidGlass(CircleShape, GlassWeight.Bar)
            .padding(NAV_INNER_PADDING),
    ) {
        val tabWidth = maxWidth / TopLevel.entries.size
        val bubbleOffset by animateDpAsState(
            targetValue = tabWidth * selectedIndex,
            animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow),
            label = "tab-bubble",
        )
        Box(
            Modifier
                .offset { IntOffset(bubbleOffset.roundToPx(), 0) }
                .width(tabWidth)
                .fillMaxHeight()
                .clip(CircleShape)
                .background(GlassDefaults.selectedFill()),
        )
        // La barra mide lo mismo con cualquier tamaño de letra: sus etiquetas crecen solo mientras quepan.
        val density = LocalDensity.current
        val maxScale = navFontScale(tabWidth)
        CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(maxScale))) {
            Row(Modifier.fillMaxSize()) {
                TopLevel.entries.forEachIndexed { index, item ->
                    val selected = index == selectedIndex
                    val color = if (selected) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant
                    val interaction = remember { MutableInteractionSource() }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .interactionStates(interaction, CircleShape)
                            .selectable(
                                selected = selected,
                                interactionSource = interaction,
                                indication = null,
                                role = Role.Tab,
                            ) {
                                // Ya en la pantalla principal de esa pestaña: no pasa nada. Desde una subpágina suya (un
                                // álbum abierto en Biblioteca, Ajustes) o desde otra pestaña, se va a su pantalla principal.
                                if (index != routeIndex) navController.openTab(item.route)
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(if (selected) item.selected else item.unselected, contentDescription = null, tint = color)
                        Text(text = stringResource(item.label), style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** Cuánto pueden crecer las etiquetas sin que se corte la más larga ("Sin conexión") en una pestaña de [tabWidth]. */
@Composable
private fun navFontScale(tabWidth: Dp): Float {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall
    val labels = TopLevel.entries.map { stringResource(it.label) }
    val density = LocalDensity.current.density
    return remember(measurer, style, labels, density, tabWidth) {
        val widest = labels.maxOf { measurer.measure(it, style, maxLines = 1, density = Density(density, 1f)).size.width }
        ((tabWidth - NAV_LABEL_MARGIN * 2).value * density / widest).coerceIn(1f, NAV_MAX_FONT_SCALE)
    }
}

/** A los lados de la etiqueta: las esquinas redondas de la pestaña la recortarían. */
private val NAV_LABEL_MARGIN = 6.dp
private val NAV_INNER_PADDING = 4.dp

/** Los enlaces de YouTube Music son canciones (se escuchan), no videos. */
private const val MUSIC_HOST = "music.youtube.com"
private const val NAV_MAX_FONT_SCALE = 1.3f

private const val SCREEN_ANIMATION_MS = SCREEN_FADE_MS

/** Fracción del ancho que se desliza: entre pestañas, al abrir una subpantalla y la que queda detrás. */
private const val TAB_SLIDE = 5
private const val PUSH_SLIDE = 4
private const val BEHIND_SLIDE = 8
