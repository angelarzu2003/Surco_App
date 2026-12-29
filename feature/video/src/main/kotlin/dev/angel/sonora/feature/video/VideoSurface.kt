package dev.angel.sonora.feature.video

import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerControlView
import androidx.media3.ui.PlayerView
import dev.angel.sonora.engine.video.VideoPlayerHolder
import dev.angel.sonora.feature.video.R
import kotlinx.coroutines.delay

/**
 * El video con los controles de Media3 (reproducir, barra, tiempo, velocidad, subtítulos y pantalla completa). Arriba,
 * cuando los controles se ven: atrás y título en pantalla completa, y el botón de calidad.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun VideoSurface(
    player: Player,
    modifier: Modifier = Modifier,
    controls: Boolean = true,
    fullscreen: Boolean = false,
    onToggleFullscreen: () -> Unit = {},
    title: String? = null,
    onBack: (() -> Unit)? = null,
    qualityLabel: String? = null,
    onQuality: (() -> Unit)? = null,
    /** Dejarlo en chiquito dentro de Surco. */
    onMinimize: (() -> Unit)? = null,
    /** Pasar a la ventana flotante (el video sigue en un cuadrito en una esquina, también fuera de Surco). */
    onFloatingWindow: (() -> Unit)? = null,
    /** Lo que se ve en lugar de la imagen con "Solo audio" (la miniatura del video). */
    still: Drawable? = null,
    /** Aviso corto abajo a la izquierda ("Patrocinio saltado"). */
    notice: String? = null,
    /** Inicio de los tramos de SponsorBlock: marcas en la barra de tiempo. */
    markers: LongArray = LongArray(0),
) {
    var controlsVisible by remember { mutableStateOf(true) }
    var seekFeedback by remember { mutableStateOf<SeekFeedback?>(null) }
    LaunchedEffect(seekFeedback) {
        if (seekFeedback != null) {
            delay(SEEK_FEEDBACK_MS)
            seekFeedback = null
        }
    }
    var view by remember { mutableStateOf<PlayerView?>(null) }
    // Al abrir un video se ven solo los botones de arriba, unos segundos; desde el primer toque van junto con los de Media3.
    LaunchedEffect(view) {
        delay(PlayerControlView.DEFAULT_SHOW_TIMEOUT_MS.toLong())
        if (view?.isControllerFullyVisible == false) controlsVisible = false
    }
    // Mientras esta pantalla estuvo detrás, el chiquito pudo quedarse con la imagen: al volver se pide otra vez.
    LifecycleStartEffect(player, view) {
        view?.player = player
        onStopOrDispose { view?.player = null }
    }
    Box(modifier.background(Color.Black)) {
        AndroidView(
            factory = { context ->
                PlayerView(context).apply {
                    setShowNextButton(false)
                    setShowPreviousButton(false)
                    setShowSubtitleButton(true)
                    keepScreenOn = true
                    setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { controlsVisible = it == View.VISIBLE })
                    // Doble toque: a la izquierda atrasa 10 s, a la derecha adelanta; más toques seguidos suman.
                    val seeker = DoubleTapSeeker(this) { forward ->
                        val step = if (forward) VideoPlayerHolder.SEEK_STEP_MS else -VideoPlayerHolder.SEEK_STEP_MS
                        val duration = player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
                        player.seekTo((player.currentPosition + step).coerceIn(0, duration))
                        val previous = seekFeedback?.takeIf { it.forward == forward }
                        seekFeedback = SeekFeedback(forward, (previous?.seconds ?: 0) + SEEK_STEP_SECONDS)
                    }
                    val detector = GestureDetector(context, seeker)
                    setOnTouchListener { _, event -> controls && detector.onTouchEvent(event) }
                }.also { view = it }
            },
            update = { view ->
                view.useController = controls
                // Media3 avisa al oyente también cuando se le dice el estado (setFullscreenButtonState): sin esta
                // comparación, al entrar a pantalla completa la vista nueva "tocaba" el botón y se salía sola.
                view.setFullscreenButtonClickListener { wanted -> if (wanted != fullscreen) onToggleFullscreen() }
                view.setFullscreenButtonState(fullscreen)
                // PlayerView la enseña sola cuando no hay imagen que reproducir.
                view.defaultArtwork = still
                view.setExtraAdGroupMarkers(markers, BooleanArray(markers.size))
            },
            onRelease = { it.player = null },
            modifier = Modifier.fillMaxSize(),
        )
        AnimatedVisibility(
            visible = controls && controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopStart).fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                onBack?.let {
                    IconButton(onClick = it) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.videos_exit_fullscreen), tint = Color.White)
                    }
                }
                onMinimize?.let {
                    IconButton(onClick = it) {
                        Icon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.videos_minimize), tint = Color.White)
                    }
                }
                if (fullscreen && title != null) {
                    Text(
                        title,
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                onFloatingWindow?.let {
                    IconButton(onClick = it) {
                        Icon(Icons.Rounded.PictureInPictureAlt, stringResource(R.string.videos_floating_window), tint = Color.White)
                    }
                }
                if (onQuality != null && qualityLabel != null) QualityChip(qualityLabel, onQuality)
            }
        }
        seekFeedback?.let { feedback ->
            Text(
                stringResource(if (feedback.forward) R.string.videos_seek_forward else R.string.videos_seek_back, feedback.seconds),
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .align(if (feedback.forward) Alignment.CenterEnd else Alignment.CenterStart)
                    .padding(horizontal = 32.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = CHIP_ALPHA))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
        AnimatedVisibility(
            visible = controls && notice != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 56.dp),
        ) {
            Text(
                notice.orEmpty(),
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = CHIP_ALPHA))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

/** Píldora "1080p ⚙" sobre el video. */
@Composable
private fun QualityChip(label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = CHIP_ALPHA))
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.videos_quality), onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(label, color = Color.White, style = MaterialTheme.typography.labelLarge)
        Icon(Icons.Rounded.Tune, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
    }
}

/** Cuánto se lleva adelantado o atrasado con los toques seguidos ("+30 s"). */
private data class SeekFeedback(val forward: Boolean, val seconds: Int)

/**
 * Toques sobre el video: uno muestra u oculta los controles (como siempre); dos seguidos adelantan o atrasan, y
 * cada toque extra mientras se ve el aviso suma otros 10 s, como en YouTube.
 */
private class DoubleTapSeeker(private val view: View, private val onSeek: (forward: Boolean) -> Unit) :
    GestureDetector.SimpleOnGestureListener() {

    private var lastSeekAt = 0L

    /** En el segundo toque Android llama primero a onDoubleTap y luego a onDown: ese onDown no debe sumar otra vez. */
    private var skipNextDown = false

    override fun onDoubleTap(e: MotionEvent): Boolean {
        seek(e)
        skipNextDown = true
        return true
    }

    /** Tercer toque y siguientes (mientras se ve el aviso): cada uno suma otros 10 s. */
    override fun onDown(e: MotionEvent): Boolean {
        if (skipNextDown) {
            skipNextDown = false
        } else if (recentlySeeked()) {
            seek(e)
        }
        return true
    }

    override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
        if (!recentlySeeked()) view.performClick()
        return true
    }

    private fun recentlySeeked() = SystemClock.uptimeMillis() - lastSeekAt < CONTINUE_MS

    private fun seek(e: MotionEvent) {
        lastSeekAt = SystemClock.uptimeMillis()
        onSeek(e.x > view.width / 2f)
    }

    private companion object {
        const val CONTINUE_MS = 800L
    }
}

private const val CHIP_ALPHA = 0.55f
private const val SEEK_FEEDBACK_MS = 800L
private const val SEEK_STEP_SECONDS = 10
