package dev.angel.sonora.feature.video

import android.view.TextureView
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toAndroidRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.performance.LocalEcoMode
import kotlinx.coroutines.delay

/**
 * El video abierto, en chiquito sobre las pantallas de Surco, para seguir viéndolo mientras se busca otra cosa. Tocarlo lo
 * vuelve a poner en grande y la ✕ lo quita. Mientras se ve en grande ([VideoActivity]) no sale.
 *
 * Al salir de Surco sigue en la ventana flotante del teléfono ([FloatingWindow]): la app entera se encoge a ese tamaño y,
 * con [floating], el video la llena él solo. Es la misma imagen, así que no se corta ni parpadea.
 */
@Composable
fun MiniVideo(floating: Boolean, modifier: Modifier = Modifier, viewModel: VideoSessionViewModel = hiltViewModel()) {
    val session = viewModel.session
    val state by session.state.collectAsStateWithLifecycle()
    val onScreen by session.onScreen.collectAsStateWithLifecycle()
    val eco = LocalEcoMode.current
    AnimatedVisibility(
        visible = state.opened != null && !onScreen,
        modifier = modifier,
        enter = if (eco) EnterTransition.None else fadeIn() + scaleIn(initialScale = SMALLER),
        exit = if (eco) ExitTransition.None else fadeOut() + scaleOut(targetScale = SMALLER),
    ) { MiniVideoCard(session, state, floating) }
}

@Composable
private fun MiniVideoCard(session: VideoSession, state: VideoUiState, floating: Boolean) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val activity = LocalActivity.current as? ComponentActivity
    val player = session.player
    val window = rememberFloatingWindow(activity, session)
    LaunchedEffect(window, state.audioOnly, state.loading, state.failed) { window?.update() }
    val playing = rememberIsPlaying(player)
    // Una TextureView se puede recortar y mover con la pantalla; la vista de siempre (SurfaceView) no.
    val surface = remember { TextureView(context).apply { isOpaque = false } }
    LifecycleStartEffect(session) {
        // En la pantalla grande o la ventana flotante la imagen es de ellas.
        if (!session.onScreen.value) {
            session.restoreImage()
            player.setVideoTextureView(surface)
        }
        onStopOrDispose {
            val stillMini = session.state.value.opened != null && !session.onScreen.value
            // Al girar el teléfono la pantalla se rehace y el video sigue; al salir de Surco, como con la pantalla apagada.
            if (stillMini && activity?.isChangingConfigurations != true) session.unseen()
        }
    }
    DisposableEffect(player) { onDispose { player.clearVideoTextureView(surface) } }
    val card = if (floating) {
        Modifier.fillMaxSize().background(Color.Black)
    } else {
        Modifier
            .width(MINI_WIDTH)
            .aspectRatio(WIDE_RATIO)
            .shadow(ELEVATION, SHAPE)
            .clip(SHAPE)
            .background(Color.Black)
            .onGloballyPositioned { window?.moved(it.boundsInWindow().roundToIntRect().toAndroidRect()) }
            .clickable(onClickLabel = stringResource(R.string.videos_open_big)) {
                focus.clearFocus()
                VideoActivity.open(context)
            }
    }
    Box(card, contentAlignment = Alignment.Center) {
        // Debajo, la miniatura: se ve mientras llega la imagen y con "Solo audio".
        Artwork(
            state.details?.thumbnailUrl,
            contentDescription = state.title,
            modifier = Modifier.fillMaxSize(),
            shape = RectangleShape,
            placeholder = Icons.Rounded.OndemandVideo,
        )
        rememberFileThumbnail(state.downloaded?.uri)?.let {
            Image(it.asImageBitmap(), contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        if (!state.audioOnly) {
            val size = rememberVideoSize(player)
            val ratio = if (size.width > 0 && size.height > 0) size.width * size.pixelWidthHeightRatio / size.height else WIDE_RATIO
            AndroidView(
                factory = { surface },
                update = { it.keepScreenOn = playing },
                modifier = Modifier.aspectRatio(ratio, matchHeightConstraintsFirst = ratio < WIDE_RATIO),
            )
        }
        // La ventana flotante trae sus propios botones.
        if (!floating && window?.isShrinking != true) MiniControls(session, playing)
    }
}

/** Pausa al centro, ✕ en la esquina y por dónde va. */
@Composable
private fun BoxScope.MiniControls(session: VideoSession, playing: Boolean) {
    val player = session.player
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = SCRIM)))
    IconButton(onClick = player::toggle) {
        Icon(
            if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            stringResource(if (playing) R.string.videos_cast_pause else R.string.videos_cast_play),
            tint = Color.White,
            modifier = Modifier.size(BIG_ICON),
        )
    }
    IconButton(onClick = session::close, modifier = Modifier.align(Alignment.TopEnd)) {
        Icon(Icons.Rounded.Close, stringResource(R.string.videos_floating_close), tint = Color.White)
    }
    Progress(player, playing, Modifier.align(Alignment.BottomStart))
}

/** Mientras haya video en chiquito, salir de Surco lo pasa a la ventana flotante; su ✕ quita el video sin cerrar Surco. */
@Composable
private fun rememberFloatingWindow(activity: ComponentActivity?, session: VideoSession): FloatingWindow? {
    val window = remember(activity, session) {
        activity?.let {
            FloatingWindow(
                activity = it,
                session = session,
                showsHere = { !session.onScreen.value },
                onClosed = {
                    session.close()
                    if (it.isInPictureInPictureMode) it.moveTaskToBack(true)
                },
            )
        }
    }
    DisposableEffect(window) {
        window?.attach()
        onDispose { window?.detach() }
    }
    return window
}

/** Por dónde va, pegado abajo. */
@Composable
private fun Progress(player: Player, playing: Boolean, modifier: Modifier) {
    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(player, playing) {
        do {
            progress = player.duration.takeIf { it > 0 }?.let { player.currentPosition.toFloat() / it } ?: 0f
            delay(PROGRESS_MS)
        } while (playing)
    }
    val color = MaterialTheme.colorScheme.primary
    Box(
        modifier.fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = SCRIM)).drawBehind {
            drawRect(color, size = Size(size.width * progress.coerceIn(0f, 1f), size.height))
        },
    )
}

@Composable
private fun rememberIsPlaying(player: Player): Boolean {
    var playing by remember(player) { mutableStateOf(player.isPlaying) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    return playing
}

private val MINI_WIDTH = 216.dp
private val BIG_ICON = 36.dp
private val ELEVATION = 8.dp
private val SHAPE = RoundedCornerShape(16.dp)
private const val WIDE_RATIO = 16f / 9f
private const val SMALLER = 0.85f
private const val SCRIM = 0.3f
private const val PROGRESS_MS = 500L
