package dev.angel.sonora.feature.video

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
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import dev.angel.sonora.core.ui.R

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
    /** Aviso corto abajo a la izquierda ("Patrocinio saltado"). */
    notice: String? = null,
    /** Inicio de los tramos de SponsorBlock: marcas en la barra de tiempo. */
    markers: LongArray = LongArray(0),
) {
    var controlsVisible by remember { mutableStateOf(true) }
    Box(modifier.background(Color.Black)) {
        AndroidView(
            factory = { context ->
                PlayerView(context).apply {
                    setShowNextButton(false)
                    setShowPreviousButton(false)
                    setShowSubtitleButton(true)
                    keepScreenOn = true
                    setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { controlsVisible = it == View.VISIBLE })
                }
            },
            update = { view ->
                view.player = player
                view.useController = controls
                // Media3 avisa al oyente también cuando se le dice el estado (setFullscreenButtonState): sin esta
                // comparación, al entrar a pantalla completa la vista nueva "tocaba" el botón y se salía sola.
                view.setFullscreenButtonClickListener { wanted -> if (wanted != fullscreen) onToggleFullscreen() }
                view.setFullscreenButtonState(fullscreen)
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
                if (onQuality != null && qualityLabel != null) QualityChip(qualityLabel, onQuality)
            }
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

private const val CHIP_ALPHA = 0.55f
