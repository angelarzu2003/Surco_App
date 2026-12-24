package dev.angel.sonora.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.angel.sonora.core.domain.repository.AppUpdate
import dev.angel.sonora.core.domain.repository.UpdateProgress
import dev.angel.sonora.core.ui.actions.LocalCanStream
import dev.angel.sonora.core.ui.actions.LocalDownloadedOnly
import dev.angel.sonora.core.ui.actions.LocalMessenger
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.flight.CoverTravel
import dev.angel.sonora.core.ui.flight.LocalArtworkFlight
import dev.angel.sonora.core.ui.flight.LocalCoverTravel
import dev.angel.sonora.core.ui.flight.TravellingCover
import dev.angel.sonora.core.ui.glass.AmbientBackground
import dev.angel.sonora.core.ui.glass.GlassDefaults
import dev.angel.sonora.core.ui.glass.LocalBackdrop
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.performance.LocalEcoMode
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.core.ui.tour.LocalTourGuide
import dev.angel.sonora.core.ui.tour.TourGuide
import dev.angel.sonora.crash.AppDiagnostics
import dev.angel.sonora.crash.CrashReportDialog
import dev.angel.sonora.feature.downloads.DOWNLOADS_ROUTE
import dev.angel.sonora.feature.home.HOME_ROUTE
import dev.angel.sonora.feature.home.YEAR_STORY_ROUTE
import dev.angel.sonora.feature.player.ExpandablePlayer
import dev.angel.sonora.feature.player.FullPlayer
import dev.angel.sonora.feature.player.MiniPlayer
import dev.angel.sonora.feature.player.PlayerScrim
import dev.angel.sonora.feature.player.PlayerViewModel
import dev.angel.sonora.feature.player.behindPlayer
import dev.angel.sonora.feature.player.miniPlayerFade
import dev.angel.sonora.feature.player.rememberPlayerSheetState
import dev.angel.sonora.feature.report.ReportTrail
import dev.angel.sonora.feature.report.Screen
import dev.angel.sonora.feature.report.navigateToReport
import dev.angel.sonora.feature.settings.SETTINGS_ROUTE
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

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
    val sheets = rememberAppSheets()
    var playerExpanded by rememberSaveable { mutableStateOf(false) }
    val links = remember(navController) { AppLinks(navController, collapsePlayer = { playerExpanded = false }) }
    val messenger = rememberMessenger(snackbarHostState)
    val actionsViewModel: TrackActionsViewModel = hiltViewModel()
    val trackActions = remember(actionsViewModel, links) { AppTrackActions(actionsViewModel, sheets, links) }
    ActionMessages(actionsViewModel, messenger, onPickArtwork = { sheets.artworkPicker = it })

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
    TrailRecorder(navController, playerExpanded)
    val whatsNew: WhatsNewViewModel = hiltViewModel()
    val tourPhase by whatsNew.phase.collectAsStateWithLifecycle()
    val tour = tourPhase != TourPhase.OFF
    val guide = remember { TourGuide() }
    CompositionLocalProvider(
        LocalCanStream provides canStream,
        LocalDownloadedOnly provides downloadedOnly,
        LocalTrackActions provides trackActions,
        LocalMessenger provides messenger,
        LocalBackdrop provides backdrop.takeIf { liveGlass },
        LocalFloatingBarsPadding provides floatingBarsHeight,
        LocalArtworkFlight provides flight,
        LocalCoverTravel provides covers.takeUnless { eco },
        LocalTourGuide provides guide,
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
                            onImportLink = { sheets.linkImport = "" },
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
                    onOpenArtist = links::onlineArtist,
                    onQualityOptions = links::qualityOptions,
                    sheet = playerSheet,
                )
            }
            FlyingArtworkLayer(flight, playerViewModel)
        }

        AppSheetsHost(sheets, trackActions, links, actionsViewModel, playerViewModel)

        // Los cuadros esperan a que termine el recorrido: son ventanas y saldrían encima de él.
        if (!tour) {
            FirstRun()
            CrashReportDialog(onReport = navController::navigateToReport)

            val iaOffer: IaOfferViewModel = hiltViewModel()
            update?.let { UpdateOffer(it, updateProgress, iaOffer, onInstallUpdate, onPostponeUpdate) }
            IaOfferDialog(iaOffer)
            BackgroundPlayDialog()
            CopiedShareOffer(onShared)
        }

        SharedTextHandler(sharedText, sheets, links, onSharedHandled)

        // Al final: va encima de todo, también del reproductor.
        WhatsNew(tourPhase, whatsNew, guide, hasSong = { playerViewModel.state.value.current != null }) { place ->
            playerExpanded = place == TourPlace.PLAYER
            navController.openTourPlace(place)
        }
    }
}

/** Lo nuevo: primero sus páginas y después el paseo por las pantallas de verdad. */
@Composable
private fun WhatsNew(phase: TourPhase, viewModel: WhatsNewViewModel, guide: TourGuide, hasSong: () -> Boolean, goTo: (TourPlace) -> Unit) {
    val eco = LocalEcoMode.current
    val enter = if (eco) EnterTransition.None else fadeIn(tween(SCREEN_ANIMATION_MS))
    val exit = if (eco) ExitTransition.None else fadeOut(tween(SCREEN_ANIMATION_MS))
    if (phase != TourPhase.OFF) LightBarIcons()
    AnimatedVisibility(phase == TourPhase.GUIDE, enter = enter, exit = exit) {
        GuidedTour(
            guide,
            hasSong,
            goTo,
            onBack = viewModel::backToPages,
            onDone = {
                goTo(TourPlace.HOME)
                viewModel.done()
            },
        )
    }
    AnimatedVisibility(phase == TourPhase.PAGES, enter = enter, exit = exit) {
        WhatsNewTour(startAtEnd = viewModel.backFromGuide, onGuide = viewModel::startGuide, onSkip = viewModel::done)
    }
}

private fun NavHostController.openTourPlace(place: TourPlace) {
    val route = when (place) {
        TourPlace.HOME, TourPlace.PLAYER -> HOME_ROUTE
        TourPlace.OFFLINE -> DOWNLOADS_ROUTE
        TourPlace.SETTINGS -> SETTINGS_ROUTE
    }
    if (currentDestination?.route != route) openTab(route)
}

/**
 * Versión nueva publicada: el cuadro sigue abierto mientras descarga e instala; "Más tarde" la deja en el botón de Inicio
 * y en Ajustes hasta que se vuelva a abrir la app (ver PostponedUpdate). Una obligatoria no se pospone.
 */
@Composable
private fun UpdateOffer(
    update: AppUpdate,
    progress: UpdateProgress,
    iaOffer: IaOfferViewModel,
    onInstall: () -> Unit,
    onPostpone: (String) -> Unit,
) {
    UpdateDialog(
        update = update,
        progress = progress,
        onUpdate = onInstall,
        onDismiss = { if (!update.required) onPostpone(update.version) },
        offerIa = iaOffer.offerWithUpdate,
        onUpdateWithIa = {
            iaOffer.updateWithLight()
            onInstall()
        },
    )
}

/** "Reportar un problema" sabe por dónde anduviste (solo en memoria): cada pantalla y el reproductor abierto. */
@Composable
private fun TrailRecorder(navController: NavController, playerExpanded: Boolean) {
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
}
