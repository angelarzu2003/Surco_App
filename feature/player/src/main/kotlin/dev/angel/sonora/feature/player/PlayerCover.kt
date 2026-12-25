package dev.angel.sonora.feature.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.Lyrics
import dev.angel.sonora.core.domain.model.PlaybackState
import dev.angel.sonora.core.ui.actions.withTouch
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.flight.LocalArtworkFlight
import dev.angel.sonora.core.ui.performance.LocalEcoMode
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.player.R as PlayerR
import kotlin.math.abs
import kotlinx.coroutines.launch

/** Portada grande: se desliza para cambiar de canción y "respira" (en pausa se achica un poco). */
@Composable
internal fun PlayerCover(state: PlaybackState, viewModel: PlayerViewModel, visualizer: VisualizerViewModel) {
    val artworkUri = state.current?.artworkUri
    val eco = LocalEcoMode.current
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
            model = artworkUri,
            contentDescription = stringResource(PlayerR.string.artwork_description),
            shape = shape,
            modifier = Modifier.matchParentSize(),
        )
        // Visualizador (si está encendido): barras que siguen la música sobre la portada.
        if (!eco) VisualizerOverlay(Modifier.matchParentSize(), visualizer)
    }
}

/**
 * La letra ocupa el lugar de la portada; título y controles siguen abajo. El avance se lee solo aquí y en la barra: el
 * resto del reproductor no se recompone a cada instante.
 */
@Composable
internal fun PlayerLyrics(state: PlaybackState, lyrics: LyricsUiState, viewModel: PlayerViewModel, tint: Color, onClose: () -> Unit) {
    val song = state.current
    val words = (lyrics as? LyricsUiState.Ready)?.lyrics?.hasWords == true
    val position = rememberSongPosition(
        viewModel.progress,
        playing = state.isPlaying,
        speed = state.speed,
        everyFrame = words && !LocalEcoMode.current,
    )
    // Solo con la letra abierta: las pruebas del reproductor no la abren.
    val translator: LyricsTranslationViewModel = hiltViewModel()
    val translation by translator.state.collectAsStateWithLifecycle()
    LaunchedEffect(lyrics) { translator.show((lyrics as? LyricsUiState.Ready)?.lyrics) }
    val romanizer: LyricsRomanizationViewModel = hiltViewModel()
    val romanization by romanizer.state.collectAsStateWithLifecycle()
    val canRomanize by romanizer.available.collectAsStateWithLifecycle()
    LaunchedEffect(lyrics) { romanizer.show((lyrics as? LyricsUiState.Ready)?.lyrics) }
    val adjuster: LyricsOffsetViewModel = hiltViewModel()
    val offset by adjuster.offset.collectAsStateWithLifecycle()
    LaunchedEffect(song?.trackId) { adjuster.show(song?.trackId) }
    var card by remember { mutableStateOf<Pair<Lyrics, Int>?>(null) }
    card?.let { (shown, line) ->
        LyricsCardSheet(
            lyrics = shown,
            startAt = line,
            song = LyricsCardSong(
                song?.title.orEmpty(),
                song?.artist.orEmpty(),
                song?.artworkUri,
                tint,
            ),
            onDismiss = { card = null },
        )
    }
    LyricsView(
        state = lyrics,
        position = position,
        onSeek = viewModel::seekTo,
        onClose = onClose,
        translation = translation,
        onTranslate = translator::toggle,
        romanization = romanization,
        onRomanize = if (canRomanize) romanizer::toggle else null,
        onShare = { shown -> card = shown to shown.lineAt(position.longValue + offset) },
        onRetry = viewModel::retryLyrics,
        sync = LyricsSync(offset, adjuster::shift, adjuster::reset),
    )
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
private const val PAUSED_ARTWORK_SCALE = 0.88f
private const val ARTWORK_SPRING_DAMPING = 0.6f
