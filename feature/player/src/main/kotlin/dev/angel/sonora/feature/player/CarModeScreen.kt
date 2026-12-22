package dev.angel.sonora.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.ui.actions.withTouch
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.format.artistOrUnknown
import dev.angel.sonora.feature.player.R

/**
 * Modo coche (plan, extras): negro para no encandilar de noche, textos grandes y botones de dedo entero (los más
 * pequeños miden 88 dp), deslizar a los lados cambia de canción y la pantalla no se apaga mientras está abierto.
 */
@Composable
fun CarModeScreen(onExit: () -> Unit, viewModel: CarModeViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    Dialog(onDismissRequest = onExit, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(
            Modifier.fillMaxSize().background(CAR_BACKGROUND).safeDrawingPadding().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.car_mode),
                    color = CAR_MUTED,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                BigRoundButton(Icons.Rounded.Close, stringResource(R.string.car_exit), SMALL_BUTTON, CAR_SURFACE, onExit)
            }
            val current = state.current
            Column(
                Modifier.weight(1f).fillMaxWidth().pointerInput(Unit) {
                    var travel = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { travel = 0f },
                        onDragEnd = {
                            if (travel < -SWIPE_PX) {
                                viewModel.next()
                            } else if (travel > SWIPE_PX) {
                                viewModel.previous()
                            }
                        },
                    ) { _, amount -> travel += amount }
                },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Artwork(
                    current?.artworkUri,
                    contentDescription = null,
                    modifier = Modifier.size(ARTWORK_SIZE),
                    shape = RoundedCornerShape(24.dp),
                )
                Spacer(Modifier.height(20.dp))
                Text(
                    current?.title ?: stringResource(R.string.car_nothing_playing),
                    color = Color.White,
                    fontSize = 30.sp,
                    // Interlineado propio: con el del sistema las dos líneas de un título largo casi se tocaban.
                    lineHeight = 36.sp,
                    fontWeight = FontWeight.Bold,
                    // Centrado como el artista (antes el título quedaba a la izquierda cuando ocupaba dos líneas).
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                current?.let {
                    Text(artistOrUnknown(it.artist), color = CAR_MUTED, fontSize = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                BigRoundButton(
                    Icons.Rounded.SkipPrevious,
                    stringResource(R.string.player_previous),
                    SMALL_BUTTON,
                    CAR_SURFACE,
                    withTouch(action = viewModel::previous),
                )
                BigRoundButton(
                    icon = if (state.showsPause) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    label = stringResource(if (state.showsPause) R.string.player_pause else R.string.player_play),
                    size = PLAY_BUTTON,
                    background = MaterialTheme.colorScheme.primary,
                    onClick = withTouch(action = viewModel::togglePlayPause),
                )
                BigRoundButton(
                    Icons.Rounded.SkipNext,
                    stringResource(R.string.player_next),
                    SMALL_BUTTON,
                    CAR_SURFACE,
                    withTouch(action = viewModel::next),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Shortcut(Icons.Rounded.AutoAwesome, stringResource(R.string.car_for_you), viewModel::playForYou)
                Shortcut(Icons.Rounded.Radio, stringResource(R.string.car_radio), viewModel::startRadio)
                Shortcut(Icons.Rounded.Shuffle, stringResource(R.string.car_shuffle), viewModel::shuffleLibrary)
            }
        }
    }
}

@Composable
private fun BigRoundButton(icon: ImageVector, label: String, size: androidx.compose.ui.unit.Dp, background: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).background(background).clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(size / 2))
    }
}

@Composable
private fun RowScope.Shortcut(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        Modifier
            .weight(1f)
            .height(SHORTCUT_HEIGHT)
            .clip(RoundedCornerShape(20.dp))
            .background(CAR_SURFACE)
            .clickable(role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp))
        Text(label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private val CAR_BACKGROUND = Color.Black
private val CAR_SURFACE = Color(0xFF1E1E24)
private val CAR_MUTED = Color(0xFFB4B4BE)
private val SMALL_BUTTON = 88.dp
private val PLAY_BUTTON = 128.dp
private val ARTWORK_SIZE = 168.dp
private val SHORTCUT_HEIGHT = 96.dp

/** Distancia de arrastre para cambiar de canción (no se activa con un roce). */
private const val SWIPE_PX = 120f
