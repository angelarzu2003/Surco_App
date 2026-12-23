package dev.angel.sonora.feature.player

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Downloading
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.angel.sonora.core.domain.model.Feedback
import dev.angel.sonora.core.domain.model.Lyrics
import dev.angel.sonora.core.domain.model.PlaybackProgress
import dev.angel.sonora.core.domain.model.PlaybackState
import dev.angel.sonora.core.domain.model.RepeatMode
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.actions.withTouch
import dev.angel.sonora.core.ui.component.ArtistLink
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.component.rememberMarqueeEnabled
import dev.angel.sonora.core.ui.component.titleMarquee
import dev.angel.sonora.core.ui.flight.LocalArtworkFlight
import dev.angel.sonora.core.ui.format.errorMessage
import dev.angel.sonora.core.ui.format.formatDuration
import dev.angel.sonora.core.ui.glass.GlassDefaults
import dev.angel.sonora.core.ui.glass.GlassWeight
import dev.angel.sonora.core.ui.glass.LiquidButton
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalBackdrop
import dev.angel.sonora.core.ui.glass.liquidGlass
import dev.angel.sonora.core.ui.glass.rememberPressProgress
import dev.angel.sonora.core.ui.glass.sink
import dev.angel.sonora.core.ui.performance.LocalEcoMode
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.core.ui.theme.rememberDominantColor
import dev.angel.sonora.feature.player.R as PlayerR
import kotlin.math.abs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/** Reproductor a pantalla completa: portada grande sobre un degradado con el color de la portada. */
@Composable
fun FullPlayer(
    onCollapse: () -> Unit,
    viewModel: PlayerViewModel = hiltViewModel(),
    /** Tocar el artista debajo del título: su página (álbumes y todas sus canciones). */
    onOpenArtist: (String) -> Unit = {},
    /** Opciones de calidad de lo que suena (las mismas del menú ⋮ de la canción), sin salir del reproductor. */
    onQualityOptions: ((Track) -> Unit)? = null,
    visualizer: VisualizerViewModel = hiltViewModel(),
    sheet: PlayerSheetState? = null,
    mixer: QueueMixViewModel = hiltViewModel(),
    queueTracks: QueueViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Con los datos del stream real en las canciones en línea ("Opus · 160 kbps · Estándar").
    val track by viewModel.displayTrack.collectAsStateWithLifecycle()
    val feedback by viewModel.feedback.collectAsStateWithLifecycle()
    // La cola sube desde abajo siguiendo al dedo (deslizar hacia arriba en cualquier parte del reproductor).
    val queue = rememberPlayerSheetState(expanded = false)
    var lyricsOpen by rememberSaveable { mutableStateOf(false) }
    var timerOpen by rememberSaveable { mutableStateOf(false) }
    var speedOpen by rememberSaveable { mutableStateOf(false) }
    var carOpen by rememberSaveable { mutableStateOf(false) }
    var castOpen by rememberSaveable { mutableStateOf(false) }
    val castStatus by viewModel.castStatus.collectAsStateWithLifecycle()
    val lyrics by viewModel.lyrics.collectAsStateWithLifecycle()
    // La letra solo se busca mientras se ve; al cerrar el reproductor deja de buscarse.
    DisposableEffect(lyricsOpen) {
        viewModel.setLyricsOpen(lyricsOpen)
        onDispose { viewModel.setLyricsOpen(false) }
    }

    BackHandler(
        onBack = {
            when {
                queue.expanded -> queue.animateTo(false)
                lyricsOpen -> lyricsOpen = false
                else -> onCollapse()
            }
        },
    )

    val current = state.current
    val background = MaterialTheme.colorScheme.background
    val darkTheme = GlassDefaults.isDark()
    val dominant = rememberDominantColor(
        model = current?.artworkUri,
        fallback = MaterialTheme.colorScheme.surfaceContainerHigh,
        darkTheme = darkTheme,
    )

    // El reproductor tiene su propia fuente de vidrio: la cápsula de controles difumina este fondo.
    val playerBackdrop = rememberLayerBackdrop()
    val liveGlass = GlassDefaults.liveGlass()
    val eco = LocalEcoMode.current
    Box(Modifier.fillMaxSize().verticalSwipes(sheet, queue, onCollapse)) {
        PlayerBackdrop(
            artworkUri = current?.artworkUri,
            tint = dominant,
            background = background,
            modifier = Modifier.fillMaxSize().then(if (liveGlass) Modifier.layerBackdrop(playerBackdrop) else Modifier),
        )
        CompositionLocalProvider(LocalBackdrop provides playerBackdrop.takeIf { liveGlass }) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    // Mientras sube la cola, el reproductor se aleja un poco detrás de ella.
                    .behindPlayer(queue)
                    .safeDrawingPadding()
                    .padding(horizontal = PLAYER_PADDING),
            ) {
                val collapse: @Composable () -> Unit = {
                    // Encima de la portada: sin recorte, al deslizarla puede pasar por aquí y no debe tapar los botones.
                    Row(Modifier.fillMaxWidth().zIndex(1f).padding(top = 4.dp)) {
                        LiquidIconButton(
                            icon = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = stringResource(PlayerR.string.player_collapse),
                            onClick = onCollapse,
                        )
                        Spacer(Modifier.weight(1f))
                        val playing = track
                        if (onQualityOptions != null && playing != null) {
                            LiquidIconButton(
                                icon = Icons.Rounded.HighQuality,
                                contentDescription = stringResource(R.string.action_quality_options),
                                onClick = { onQualityOptions(playing) },
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        LiquidIconButton(
                            icon = castIcon(castStatus),
                            contentDescription = stringResource(PlayerR.string.cast_action),
                            onClick = { castOpen = true },
                            tint = MaterialTheme.colorScheme.primary.takeIf { castStatus.connected != null },
                        )
                        Spacer(Modifier.width(8.dp))
                        LiquidIconButton(Icons.Rounded.DirectionsCar, stringResource(PlayerR.string.car_mode), onClick = { carOpen = true })
                    }
                }
                // La portada usa el espacio que sobra: el cuadrado más grande que cabe. Así los controles
                // nunca quedan fuera de la pantalla en teléfonos pequeños, en horizontal o en pantalla dividida.
                val artwork: @Composable (Modifier, Modifier) -> Unit = { modifier, shared ->
                    // Sin recorte: al deslizar la portada para cambiar de canción sale completa por el borde de la
                    // pantalla en vez de verse cortada por los lados de su caja.
                    Box(modifier, contentAlignment = Alignment.Center) {
                        if (lyricsOpen) {
                            // La letra ocupa el lugar de la portada; título y controles siguen abajo. El avance se lee
                            // solo aquí y en la barra: el resto del reproductor no se recompone a cada instante.
                            val words = (lyrics as? LyricsUiState.Ready)?.lyrics?.hasWords == true
                            val position = rememberSongPosition(
                                viewModel.progress,
                                playing = state.isPlaying,
                                speed = state.speed,
                                everyFrame = words && !eco,
                            )
                            // Solo con la letra abierta: las pruebas del reproductor no la abren.
                            val translator: LyricsTranslationViewModel = hiltViewModel()
                            val translation by translator.state.collectAsStateWithLifecycle()
                            LaunchedEffect(lyrics) { translator.show((lyrics as? LyricsUiState.Ready)?.lyrics) }
                            val romanizer: LyricsRomanizationViewModel = hiltViewModel()
                            val romanization by romanizer.state.collectAsStateWithLifecycle()
                            val canRomanize by romanizer.available.collectAsStateWithLifecycle()
                            LaunchedEffect(lyrics) { romanizer.show((lyrics as? LyricsUiState.Ready)?.lyrics) }
                            var card by remember { mutableStateOf<Pair<Lyrics, Int>?>(null) }
                            card?.let { (shown, line) ->
                                LyricsCardSheet(
                                    lyrics = shown,
                                    startAt = line,
                                    song = LyricsCardSong(
                                        current?.title.orEmpty(),
                                        current?.artist.orEmpty(),
                                        current?.artworkUri,
                                        dominant,
                                    ),
                                    onDismiss = { card = null },
                                )
                            }
                            LyricsView(
                                state = lyrics,
                                position = position,
                                onSeek = viewModel::seekTo,
                                onClose = { lyricsOpen = false },
                                translation = translation,
                                onTranslate = translator::toggle,
                                romanization = romanization,
                                onRomanize = if (canRomanize) romanizer::toggle else null,
                                onShare = { shown -> card = shown to shown.lineAt(position.longValue) },
                                onRetry = viewModel::retryLyrics,
                            )
                        } else {
                            val shape = RoundedCornerShape(Dimens.PlayerArtworkCorner)
                            val flight = LocalArtworkFlight.current
                            // 3.0: la portada "respira": en pausa se achica un poco y al sonar vuelve con un rebote suave.
                            val breath by animateFloatAsState(
                                targetValue = if (state.showsPause || eco) 1f else PAUSED_ARTWORK_SCALE,
                                animationSpec = spring(dampingRatio = ARTWORK_SPRING_DAMPING, stiffness = Spring.StiffnessLow),
                                label = "portada",
                            )
                            Box(
                                Modifier
                                    .aspectRatio(1f, matchHeightConstraintsFirst = true)
                                    .then(shared)
                                    .testTag(ARTWORK_TAG)
                                    .then(playerSpot { breath })
                                    .swipeToChangeTrack(
                                        canGoNext = state.hasNext,
                                        onNext = withTouch(action = viewModel::skipNext),
                                        onPrevious = withTouch(action = viewModel::swipeToPrevious),
                                    )
                                    // Solo el dibujo se achica: el área para deslizar sigue completa.
                                    .graphicsLayer {
                                        scaleX = breath
                                        scaleY = breath
                                        // Mientras viaja desde el mini reproductor la dibuja FlyingArtwork.
                                        alpha = flight?.playerAlpha ?: 1f
                                    }
                                    .clip(shape),
                            ) {
                                Artwork(
                                    model = current?.artworkUri,
                                    contentDescription = stringResource(PlayerR.string.artwork_description),
                                    shape = shape,
                                    modifier = Modifier.matchParentSize(),
                                )
                                // Visualizador (si está encendido): barras que siguen la música sobre la portada.
                                if (!eco) VisualizerOverlay(Modifier.matchParentSize(), visualizer)
                            }
                        }
                    }
                }
                val details: @Composable (Boolean) -> Unit = { queueInline ->
                    PlayerDetails(
                        state = state,
                        track = track,
                        feedback = feedback,
                        viewModel = viewModel,
                        visualizer = visualizer,
                        onOpenQueue = { queue.animateTo(true) },
                        onToggleLyrics = { lyricsOpen = !lyricsOpen },
                        onOpenTimer = { timerOpen = true },
                        onOpenSpeed = { speedOpen = true },
                        onOpenArtist = onOpenArtist,
                        queueInline = queueInline,
                    )
                }

                if (maxWidth > maxHeight) {
                    // Horizontal: portada a la izquierda y controles a la derecha, como en YouTube Music.
                    Column(Modifier.fillMaxSize()) {
                        collapse()
                        Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            artwork(Modifier.weight(1f).fillMaxHeight().padding(bottom = 16.dp), Modifier)
                            Spacer(Modifier.width(PLAYER_PADDING))
                            Column(
                                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) { details(false) }
                        }
                    }
                } else {
                    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                        collapse()
                        artwork(Modifier.weight(1f).fillMaxWidth().padding(vertical = 12.dp), Modifier)
                        details(true)
                        QueueGrip(onOpen = { queue.animateTo(true) }) {
                            Text(
                                // Como YouTube Music: abajo dice de dónde viene lo que suena ("Mix otukare").
                                state.queueTitle ?: stringResource(PlayerR.string.player_up_next),
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                    }
                }
            }
        }
        QueuePanel(queue) { nestedScroll ->
            val automix by mixer.automix.collectAsStateWithLifecycle()
            QueueList(
                state = state,
                onPlay = viewModel::playQueueItem,
                onMove = viewModel::moveQueueItem,
                onRemove = viewModel::removeQueueItem,
                onOrderForMix = if (automix) mixer::orderForMix else null,
                queue = queueTracks,
                nestedScroll = nestedScroll,
            )
        }
    }

    if (carOpen) CarModeScreen(onExit = { carOpen = false })

    if (castOpen) {
        CastSheet(
            status = castStatus,
            onSearch = viewModel::searchCastDevices,
            onConnect = viewModel::castTo,
            onBrowser = viewModel::castToBrowser,
            onStop = viewModel::stopCasting,
            onDismiss = { castOpen = false },
        )
    }

    if (timerOpen) {
        SleepTimerSheet(
            current = state.sleepTimer,
            now = System::currentTimeMillis,
            onSelect = {
                viewModel.setSleepTimer(it)
                timerOpen = false
            },
            onDismiss = { timerOpen = false },
        )
    }
    if (speedOpen) {
        SpeedSheet(current = state.speed, onSelect = viewModel::setSpeed, onDismiss = { speedOpen = false })
    }
}

/**
 * Fondo del reproductor: la portada muy difuminada (Android 12+) sobre un degradado con su color,
 * y un velo hacia abajo para que los controles siempre se lean.
 */
@Composable
private fun PlayerBackdrop(artworkUri: String?, tint: Color, background: Color, modifier: Modifier = Modifier) {
    val context = LocalPlatformContext.current
    Box(modifier.background(Brush.verticalGradient(listOf(tint, background)))) {
        if (artworkUri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !LocalEcoMode.current) {
            // 3.0: el fondo pasa de una portada a otra sin salto.
            Crossfade(targetState = artworkUri, animationSpec = tween(BACKDROP_FADE_MS), label = "fondo") { uri ->
                AsyncImage(
                    // Muy difuminada no se nota la resolución; una miniatura pesa una fracción en memoria.
                    model = remember(uri) { ImageRequest.Builder(context).data(uri).size(BACKDROP_ART_PX).build() },
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().blur(BACKDROP_BLUR).alpha(BACKDROP_ART_ALPHA),
                )
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color.Transparent, background.copy(alpha = BACKDROP_SCRIM_ALPHA)))),
        )
    }
}

/** Título, calidad, barra de progreso, controles y botón de la cola (igual en vertical y horizontal). */
@Composable
private fun PlayerDetails(
    state: PlaybackState,
    track: Track?,
    feedback: Feedback?,
    viewModel: PlayerViewModel,
    visualizer: VisualizerViewModel,
    onOpenQueue: () -> Unit,
    onToggleLyrics: () -> Unit,
    onOpenTimer: () -> Unit,
    onOpenSpeed: () -> Unit,
    onOpenArtist: (String) -> Unit,
    /** En vertical la lista se abre con la rayita de abajo: no hace falta el botón de la cola. */
    queueInline: Boolean = false,
) {
    val current = state.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // 3.0: al cambiar de canción, el título nuevo sube y el anterior se desvanece (sin animación en Modo Eco).
            val eco = LocalEcoMode.current
            AnimatedContent(
                targetState = current,
                contentKey = { it?.key },
                transitionSpec = {
                    if (eco) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        (fadeIn(tween(TITLE_ANIMATION_MS)) + slideInVertically(tween(TITLE_ANIMATION_MS)) { it / 2 }) togetherWith
                            (fadeOut(tween(TITLE_ANIMATION_MS / 2)) + slideOutVertically(tween(TITLE_ANIMATION_MS)) { -it / 2 })
                    }
                },
                modifier = Modifier.weight(1f),
                label = "titulo",
            ) { shown ->
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        text = shown?.title.orEmpty(),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.titleMarquee(rememberMarqueeEnabled()),
                    )
                    ArtistLink(
                        artist = shown?.artist.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        enabled = shown?.artistLinkable != false,
                        onOpen = onOpenArtist,
                    )
                }
            }
            track?.takeIf { it.isRemote }?.let { DownloadButton(it) }
            FeedbackButtons(feedback, withTouch(HapticFeedbackType.Confirm, viewModel::toggleLike), viewModel::toggleDislike)
        }
        // La calidad está en los ⋮ de cada canción; aquí solo los errores.
        state.error?.let { error ->
            Text(
                text = errorMessage(error),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            )
        }
        Spacer(Modifier.height(16.dp))

        SeekBar(viewModel.progress, onSeek = viewModel::seekTo)
        Spacer(Modifier.height(8.dp))

        Controls(
            isPlaying = state.showsPause,
            isLoading = state.isLoading,
            shuffle = state.shuffleEnabled,
            repeat = state.repeatMode,
            hasNext = state.hasNext,
            onShuffle = viewModel::toggleShuffle,
            onPrevious = withTouch(action = viewModel::skipPrevious),
            onPlayPause = withTouch(action = viewModel::togglePlayPause),
            onNext = withTouch(action = viewModel::skipNext),
            onRepeat = viewModel::cycleRepeatMode,
        )
        Spacer(Modifier.height(12.dp))
        // Cola, letra, temporizador y velocidad: botones compactos para que quepan en cualquier ancho.
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!queueInline) {
                LiquidIconButton(
                    Icons.AutoMirrored.Rounded.QueueMusic,
                    stringResource(PlayerR.string.player_up_next),
                    onClick = onOpenQueue,
                )
            }
            LiquidButton(onClick = onToggleLyrics) {
                Icon(Icons.Rounded.Lyrics, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(
                    stringResource(PlayerR.string.player_lyrics),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
            if (!LocalEcoMode.current) VisualizerButton(visualizer)
            LiquidIconButton(
                icon = if (state.sleepTimer != null) Icons.Rounded.Bedtime else Icons.Outlined.Bedtime,
                contentDescription = state.sleepTimer?.let { sleepStatus(it) } ?: stringResource(PlayerR.string.player_sleep_timer),
                onClick = onOpenTimer,
            )
            LiquidButton(onClick = onOpenSpeed) {
                Text(speedLabel(state.speed), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/**
 * Descargar solo la canción en línea que suena (antes el único botón era el de la cola, que bajaba toda la lista, p. ej.
 * todos los resultados de una búsqueda). Al tocarlo queda en "Descargando…" hasta que la biblioteca la marca descargada.
 */
@Composable
private fun DownloadButton(track: Track) {
    val actions = LocalTrackActions.current
    var requested by remember(track.id) { mutableStateOf(false) }
    when {
        track.downloaded -> IconButton(onClick = {}, enabled = false) {
            Icon(Icons.Rounded.DownloadDone, stringResource(PlayerR.string.player_downloaded), tint = MaterialTheme.colorScheme.primary)
        }

        requested -> IconButton(onClick = {}, enabled = false) {
            Icon(Icons.Rounded.Downloading, stringResource(R.string.download_running))
        }

        else -> IconButton(onClick = {
            requested = true
            actions.download(listOf(track))
        }) {
            Icon(Icons.Rounded.Download, stringResource(R.string.action_download))
        }
    }
}

/** Interruptores: TalkBack dice "Me gusta, activado" en vez de un botón que cambia de nombre. */
@Composable
private fun FeedbackButtons(feedback: Feedback?, onLike: () -> Unit, onDislike: () -> Unit) {
    IconToggleButton(checked = feedback == Feedback.DISLIKE, onCheckedChange = { onDislike() }) {
        if (feedback == Feedback.DISLIKE) {
            Icon(Icons.Rounded.ThumbDown, stringResource(PlayerR.string.action_dislike))
        } else {
            Icon(Icons.Outlined.ThumbDown, stringResource(PlayerR.string.action_dislike))
        }
    }
    IconToggleButton(checked = feedback == Feedback.LIKE, onCheckedChange = { onLike() }) {
        if (feedback == Feedback.LIKE) {
            Icon(Icons.Rounded.ThumbUp, stringResource(R.string.action_like), tint = MaterialTheme.colorScheme.primary)
        } else {
            Icon(Icons.Outlined.ThumbUp, stringResource(R.string.action_like))
        }
    }
}

@Composable
private fun SeekBar(progressFlow: Flow<PlaybackProgress>, onSeek: (Long) -> Unit) {
    val progress by progressFlow.collectAsStateWithLifecycle(PlaybackProgress())
    // Mientras se arrastra se muestra la posición del dedo, no la del reproductor.
    var dragging by remember { mutableStateOf<Float?>(null) }
    val fraction = dragging ?: progress.fraction
    val seekLabel = stringResource(PlayerR.string.player_seek)
    SeekLine(
        fraction = fraction,
        enabled = progress.durationMs > 0,
        onDrag = { dragging = it },
        onDragEnd = {
            dragging?.let { onSeek((it * progress.durationMs).toLong()) }
            dragging = null
        },
        label = seekLabel,
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        val style = MaterialTheme.typography.labelSmall
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        Text(formatDuration((fraction * progress.durationMs).toLong()), style = style, color = color)
        Text(formatDuration(progress.durationMs), style = style, color = color)
    }
}

@Composable
private fun Controls(
    isPlaying: Boolean,
    isLoading: Boolean,
    shuffle: Boolean,
    repeat: RepeatMode,
    hasNext: Boolean,
    onShuffle: () -> Unit,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onRepeat: () -> Unit,
) {
    val active = MaterialTheme.colorScheme.primary
    val inactive = LocalContentColor.current
    // Cápsula de vidrio con los controles; el botón principal va sólido para que destaque.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlass(CircleShape, GlassWeight.Bar)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onShuffle) {
            Icon(
                Icons.Rounded.Shuffle,
                stringResource(if (shuffle) PlayerR.string.player_shuffle_on else PlayerR.string.player_shuffle_off),
                tint = if (shuffle) active else inactive,
            )
        }
        IconButton(onClick = onPrevious, modifier = Modifier.size(CONTROL_SIZE)) {
            Icon(Icons.Rounded.SkipPrevious, stringResource(PlayerR.string.player_previous), Modifier.size(ICON_SIZE))
        }
        Box(contentAlignment = Alignment.Center) {
            val interaction = remember { MutableInteractionSource() }
            val press = rememberPressProgress(interaction)
            FilledIconButton(
                onClick = onPlayPause,
                interactionSource = interaction,
                modifier = Modifier.size(PLAY_BUTTON_SIZE).graphicsLayer { sink(press()) },
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.onSurface,
                    contentColor = MaterialTheme.colorScheme.surface,
                ),
            ) {
                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.surface) {
                    // 3.0: el ícono cambia girando un poco y creciendo, en vez de saltar de uno a otro.
                    AnimatedContent(
                        targetState = isPlaying,
                        transitionSpec = {
                            (scaleIn(tween(ICON_ANIMATION_MS), initialScale = 0.6f) + fadeIn(tween(ICON_ANIMATION_MS))) togetherWith
                                (scaleOut(tween(ICON_ANIMATION_MS), targetScale = 0.6f) + fadeOut(tween(ICON_ANIMATION_MS)))
                        },
                        label = "reproducir",
                    ) { playing ->
                        if (playing) {
                            Icon(Icons.Rounded.Pause, stringResource(PlayerR.string.player_pause), Modifier.size(ICON_SIZE))
                        } else {
                            Icon(Icons.Rounded.PlayArrow, stringResource(PlayerR.string.player_play), Modifier.size(ICON_SIZE))
                        }
                    }
                }
            }
            LoadingRing(isLoading, Modifier.size(PLAY_BUTTON_SIZE))
        }
        IconButton(onClick = onNext, enabled = hasNext, modifier = Modifier.size(CONTROL_SIZE)) {
            Icon(Icons.Rounded.SkipNext, stringResource(PlayerR.string.player_next), Modifier.size(ICON_SIZE))
        }
        IconButton(onClick = onRepeat) {
            when (repeat) {
                RepeatMode.OFF -> Icon(Icons.Rounded.Repeat, stringResource(PlayerR.string.player_repeat_off), tint = inactive)
                RepeatMode.ALL -> Icon(Icons.Rounded.Repeat, stringResource(PlayerR.string.player_repeat_all), tint = active)
                RepeatMode.ONE -> Icon(Icons.Rounded.RepeatOne, stringResource(PlayerR.string.player_repeat_one), tint = active)
            }
        }
    }
}

/**
 * Deslizar la portada cambia de canción: hacia la izquierda la siguiente, hacia la derecha la anterior (igual que el
 * mini reproductor, el modo coche y las demás apps de música; antes iba al revés y, en la primera canción de la
 * cola, deslizar a la izquierda volvía a empezar la misma). La portada
 * sigue al dedo; si no pasa del umbral (o no hay siguiente), regresa a su lugar. Al cambiar, sale por el lado del
 * gesto y la nueva entra por el contrario.
 */
@Composable
private fun Modifier.swipeToChangeTrack(canGoNext: Boolean, onNext: () -> Unit, onPrevious: () -> Unit): Modifier {
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val threshold = with(LocalDensity.current) { SWIPE_THRESHOLD.toPx() }
    val next by rememberUpdatedState(onNext)
    val previous by rememberUpdatedState(onPrevious)
    return this
        .pointerInput(canGoNext) {
            val width = size.width.toFloat()
            detectHorizontalDragGestures(
                onDragEnd = {
                    scope.launch {
                        val x = offset.value
                        val action = when {
                            x < -threshold && canGoNext -> next
                            x > threshold -> previous
                            else -> null
                        }
                        if (action == null) {
                            offset.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
                        } else {
                            val direction = if (x > 0) 1f else -1f
                            offset.animateTo(direction * width, tween(SWIPE_OUT_MS))
                            action()
                            offset.snapTo(-direction * width * SWIPE_ENTER_FRACTION)
                            offset.animateTo(0f, tween(SWIPE_IN_MS))
                        }
                    }
                },
                onDragCancel = { scope.launch { offset.animateTo(0f) } },
            ) { change, dragAmount ->
                change.consume()
                scope.launch { offset.snapTo(offset.value + dragAmount) }
            }
        }
        .graphicsLayer {
            translationX = offset.value
            alpha = 1f - (abs(offset.value) / size.width.coerceAtLeast(1f) * SWIPE_FADE).coerceIn(0f, SWIPE_FADE)
        }
}

internal const val ARTWORK_TAG = "player-artwork"
private val SWIPE_THRESHOLD = 72.dp
private const val SWIPE_OUT_MS = 160
private const val SWIPE_IN_MS = 220
private const val SWIPE_ENTER_FRACTION = 0.35f
private const val SWIPE_FADE = 0.6f

/**
 * Gestos verticales del reproductor; el primer movimiento decide a quién le toca todo el gesto:
 * - Hacia arriba sube la cola ([queue]) con el dedo, desde abajo y sin saltos: se ve toda la animación, se puede
 *   detener o regresar a medio camino y al soltar se abre o se cierra según la velocidad y la posición.
 * - Hacia abajo minimiza el reproductor. Con [sheet], el reproductor baja con el dedo (se puede arrepentir a medio
 *   camino) y al soltar termina con la velocidad del gesto; sin él, basta pasar un umbral.
 *
 * La velocidad se mide con el recorrido del dedo: el reproductor se mueve con él y su posición local no sirve.
 */
private fun Modifier.verticalSwipes(sheet: PlayerSheetState?, queue: PlayerSheetState, onCollapse: () -> Unit): Modifier =
    pointerInput(sheet, queue) {
        val threshold = COLLAPSE_THRESHOLD.toPx()
        var total = 0f
        var opensQueue: Boolean? = null
        val tracker = VelocityTracker()
        detectVerticalDragGestures(
            onDragStart = {
                total = 0f
                opensQueue = null
                tracker.resetTracking()
            },
            onDragEnd = {
                val velocity = tracker.calculateVelocity().y
                when {
                    opensQueue == true -> queue.settle(velocity)
                    sheet != null -> if (!sheet.settle(velocity)) onCollapse()
                    total > threshold -> onCollapse()
                }
            },
            onDragCancel = { if (opensQueue == true) queue.settle(0f) else sheet?.settle(0f) },
        ) { change, dy ->
            change.consume()
            total += dy
            tracker.addPosition(change.uptimeMillis, Offset(0f, total))
            val toQueue = opensQueue ?: (dy < 0f).also { opensQueue = it }
            when {
                toQueue -> queue.dragBy(dy)

                // Ya arriba del todo el reproductor solo baja.
                sheet != null && (dy > 0 || sheet.progress.value < 1f) -> sheet.dragBy(dy)
            }
        }
    }

private const val BACKDROP_ART_ALPHA = 0.55f
private const val BACKDROP_SCRIM_ALPHA = 0.85f
private val BACKDROP_BLUR = 80.dp
private const val BACKDROP_ART_PX = 128
private const val BACKDROP_FADE_MS = 600
private const val TITLE_ANIMATION_MS = 320
private const val ICON_ANIMATION_MS = 180
private const val PAUSED_ARTWORK_SCALE = 0.88f
private const val ARTWORK_SPRING_DAMPING = 0.6f
private val PLAYER_PADDING = 24.dp
private val CONTROL_SIZE = 56.dp
private val PLAY_BUTTON_SIZE = 72.dp
private val ICON_SIZE = 36.dp
private val COLLAPSE_THRESHOLD = 96.dp
