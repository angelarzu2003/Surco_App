package dev.angel.sonora.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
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
import dev.angel.sonora.core.ui.glass.LightBarIcons
import dev.angel.sonora.core.ui.glass.LocalBackdrop
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.performance.LocalEcoMode
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.core.ui.tour.LocalTourGuide
import dev.angel.sonora.core.ui.tour.TourGuide
import dev.angel.sonora.crash.AppDiagnostics
import dev.angel.sonora.crash.CrashReportDialog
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
import dev.angel.sonora.feature.video.FloatOnBack
import dev.angel.sonora.feature.video.MiniVideo
import dev.angel.sonora.feature.video.rememberInFloatingWindow
import dev.angel.sonora.shortcuts.AppShortcut
import dev.angel.sonora.shortcuts.ShortcutHandler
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
    shortcut: AppShortcut? = null,
    onShortcutHandled: () -> Unit = {},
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
    // Lo que tapa el video en chiquito: las listas dejan ese hueco al final para que nada quede debajo.
    var miniVideoHeight by remember { mutableStateOf(0.dp) }

    val canStream by actionsViewModel.canStream.collectAsStateWithLifecycle()
    val downloadedOnly by actionsViewModel.downloadedOnly.collectAsStateWithLifecycle()
    // Reproductor expandible guiado por el gesto (0 = mini, 1 = pantalla completa).
    val playerSheet = rememberPlayerSheetState(playerExpanded)
    val flight = rememberArtworkFlight(playerSheet)
    val covers = remember { CoverTravel() }
    val eco = LocalEcoMode.current
    LaunchedEffect(playerExpanded) { playerSheet.animateTo(playerExpanded) }
    LaunchedEffect(playerSheet.expanded) { playerExpanded = playerSheet.expanded }
    CloseEmptyPlayer(playerViewModel.state, playerExpanded) { playerExpanded = false }
    TrailRecorder(navController, playerExpanded)
    val whatsNew: WhatsNewViewModel = hiltViewModel()
    val tourPhase by whatsNew.phase.collectAsStateWithLifecycle()
    val tour = tourPhase != TourPhase.OFF
    // El aviso de versión nueva espera a que termine el recorrido.
    val offered = update.takeUnless { tour }
    var showChanges by rememberSaveable { mutableStateOf(false) }
    val covered = tour || showChanges || offered != null
    val guide = remember { TourGuide() }
    if (covered) LightBarIcons()
    // Se salió de la app con un video en chiquito: Surco entero está en la ventana flotante y ahí solo se ve el video.
    val floating = rememberInFloatingWindow()
    FloatOnBack()
    val route = navController.currentBackStackEntryAsState().value?.destination?.route
    // La historia de "Tu año en Surco" ocupa toda la pantalla: sin nada flotando encima.
    val fullScreenStory = route?.startsWith(YEAR_STORY_ROUTE) == true
    CompositionLocalProvider(
        LocalCanStream provides canStream,
        LocalDownloadedOnly provides downloadedOnly,
        LocalTrackActions provides trackActions,
        LocalMessenger provides messenger,
        LocalBackdrop provides backdrop.takeIf { liveGlass },
        LocalFloatingBarsPadding provides floatingBarsHeight + miniVideoHeight,
        LocalArtworkFlight provides flight,
        LocalCoverTravel provides covers.takeUnless { eco },
        LocalTourGuide provides guide,
    ) {
        Box(Modifier.fillMaxSize().then(if (covered) Modifier.clearAndSetSemantics {} else Modifier)) {
            // Con el reproductor abierto, TalkBack no debe leer la pantalla que quedó detrás.
            val behind = Modifier
                .fillMaxSize()
                .behindPlayer(playerSheet)
                .then(if (playerExpanded) Modifier.clearAndSetSemantics {} else Modifier)
            Box(Modifier.asideWhile(floating).then(behind)) {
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
                            onImportFile = { sheets.fileImport = it },
                            onOpenPlayer = { playerExpanded = true },
                            onOpenWhatsNew = whatsNew::open,
                            onOpenChanges = { showChanges = true },
                        )
                        if (!eco) TravellingCover(covers)
                    }
                }

                // Mini reproductor y navegación flotan sobre el contenido, como píldoras de vidrio.
                if (!fullScreenStory) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .onSizeChanged { floatingBarsHeight = with(density) { it.height.toDp() } }
                            .navigationBarsPadding()
                            .padding(horizontal = Dimens.FloatingBarMargin)
                            .padding(bottom = Dimens.FloatingBarMargin),
                        verticalArrangement = Arrangement.spacedBy(BARS_GAP),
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
            }

            // Aparte de lo demás: en la ventana flotante del teléfono es lo único que queda.
            Box(if (floating) Modifier.fillMaxSize() else behind) {
                if (!fullScreenStory) {
                    val corner = Modifier
                        .align(Alignment.BottomEnd)
                        .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))
                        .padding(end = Dimens.FloatingBarMargin, bottom = floatingBarsHeight + BARS_GAP)
                        .onSizeChanged { size ->
                            miniVideoHeight = if (size.height == 0) 0.dp else with(density) { size.height.toDp() } + BARS_GAP
                        }
                    Box(if (floating) Modifier.fillMaxSize() else corner) { MiniVideo(floating) }
                }
                if (!floating) {
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = floatingBarsHeight),
                    )
                }
            }

            Box(Modifier.asideWhile(floating).fillMaxSize()) {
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
                        onQuality = { sheets.playingQuality = true },
                        sheet = playerSheet,
                    )
                }
                FlyingArtworkLayer(flight, playerViewModel)
            }
        }

        AppSheetsHost(sheets, trackActions, links, actionsViewModel, playerViewModel)

        // Los cuadros esperan a que terminen el recorrido y los cambios de versión: son ventanas y saldrían encima.
        if (!covered) {
            FirstRun()
            CrashReportDialog(onReport = navController::navigateToReport)

            IaOfferDialog()
            BackgroundPlayDialog()
            CopiedShareOffer(onShared)
            NoSpaceNotice()
        }

        SharedTextHandler(sharedText, sheets, links, onSharedHandled)
        ShortcutHandler(shortcut, links, onShortcutHandled)

        // Al final: van encima de todo, también del reproductor.
        Box(Modifier.asideWhile(floating)) {
            OnTop(Unit.takeIf { showChanges }) { InstalledChangesScreen(onClose = { showChanges = false }) }
            OnTop(offered) { UpdateOffer(it, updateProgress, onInstallUpdate, onPostponeUpdate) }
            WhatsNew(tourPhase, whatsNew, guide) { route ->
                playerExpanded = false
                if (navController.currentDestination?.route != route) navController.openTab(route)
            }
        }
    }
}

/** Una pantalla entera encima de la app mientras haya [target]; al quitarse se despide con lo último que enseñaba. */
@Composable
private fun <T : Any> OnTop(target: T?, content: @Composable (T) -> Unit) {
    val eco = LocalEcoMode.current
    AnimatedContent(
        target,
        transitionSpec = {
            val enter = if (eco) EnterTransition.None else fadeIn(tween(SCREEN_ANIMATION_MS))
            val exit = if (eco) ExitTransition.None else fadeOut(tween(SCREEN_ANIMATION_MS))
            enter togetherWith exit using null
        },
        contentKey = { it != null },
        label = "encima",
    ) { shown -> if (shown != null) content(shown) }
}

/** Lo nuevo: el mosaico de cambios y, a quien acaba de instalar la app, las páginas del recorrido y el paseo por la app de verdad. */
@Composable
private fun WhatsNew(phase: TourPhase, viewModel: WhatsNewViewModel, guide: TourGuide, goTo: (String) -> Unit) {
    val eco = LocalEcoMode.current
    val enter = if (eco) EnterTransition.None else fadeIn(tween(SCREEN_ANIMATION_MS))
    val exit = if (eco) ExitTransition.None else fadeOut(tween(SCREEN_ANIMATION_MS))
    // Si siguen las páginas, el mosaico se queda debajo hasta que lo tapan: si no, a medio cambio se vería la app.
    val exitChanges =
        if (eco || phase != TourPhase.PAGES) exit else fadeOut(tween(SCREEN_ANIMATION_MS, delayMillis = SCREEN_ANIMATION_MS))
    AnimatedVisibility(phase == TourPhase.CHANGES, enter = enter, exit = exitChanges) {
        InstalledChangesScreen(onClose = viewModel::closeChanges, opening = true)
    }
    AnimatedVisibility(phase == TourPhase.GUIDE, enter = enter, exit = exit) {
        GuidedTour(
            guide,
            onOpen = { goTo(SETTINGS_ROUTE) },
            onBack = viewModel::backToPages,
            onDone = {
                goTo(HOME_ROUTE)
                viewModel.done()
            },
        )
    }
    AnimatedVisibility(phase == TourPhase.PAGES, enter = enter, exit = exit) {
        WhatsNewTour(startAtEnd = viewModel.backFromGuide, onGuide = viewModel::startGuide, onSkip = viewModel::done)
    }
}

/**
 * Versión nueva publicada: el aviso sigue abierto mientras descarga e instala; "Más tarde" la deja en el botón de Inicio
 * y en Ajustes hasta que se vuelva a abrir la app (ver PostponedUpdate). Una obligatoria no se pospone.
 */
@Composable
private fun UpdateOffer(
    update: AppUpdate,
    progress: UpdateProgress,
    onInstall: () -> Unit,
    onPostpone: (String) -> Unit,
    iaOffer: IaOfferViewModel = hiltViewModel(),
) {
    UpdateScreen(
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

/** Entre lo que flota abajo: el video en chiquito, el mini reproductor y la barra. */
private val BARS_GAP = 8.dp
