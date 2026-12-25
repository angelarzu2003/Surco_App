package dev.angel.sonora.feature.player

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.playback.AudioSpectrum
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalMessenger
import dev.angel.sonora.core.ui.component.SonoraDialog
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.feature.player.R as PlayerR
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class VisualizerViewModel @Inject constructor(private val settings: SettingsRepository, private val spectrum: AudioSpectrum) :
    ViewModel(screenScope()) {

    private val permission = MutableStateFlow(spectrum.permissionGranted)

    val enabled: StateFlow<Boolean> = combine(settings.settings.map { it.visualizer }, permission) { on, granted -> on && granted }
        .keepTrying()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), false)

    /** null con el visualizador apagado. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val bands: StateFlow<FloatArray?> = enabled
        .flatMapLatest { on -> if (on) spectrum.bands(BANDS) else flowOf(null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    val needsPermission: Boolean get() = !spectrum.permissionGranted

    fun setEnabled(on: Boolean) {
        permission.value = spectrum.permissionGranted
        viewModelScope.launch { settings.setVisualizer(on) }
    }

    private companion object {
        const val BANDS = 28
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

/** Botón de la fila de herramientas: enciende o apaga las barras (pide el permiso la primera vez). */
@Composable
internal fun VisualizerButton(viewModel: VisualizerViewModel = hiltViewModel()) {
    val enabled by viewModel.enabled.collectAsStateWithLifecycle()
    var explaining by rememberSaveable { mutableStateOf(false) }
    val messenger = LocalMessenger.current
    val deniedText = stringResource(PlayerR.string.visualizer_denied)
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.setEnabled(true) else messenger.show(deniedText)
    }
    LiquidIconButton(
        icon = Icons.Rounded.GraphicEq,
        contentDescription = stringResource(if (enabled) PlayerR.string.visualizer_off else PlayerR.string.visualizer_on),
        onClick = {
            when {
                enabled -> viewModel.setEnabled(false)
                viewModel.needsPermission -> explaining = true
                else -> viewModel.setEnabled(true)
            }
        },
        tint = if (enabled) MaterialTheme.colorScheme.primary else null,
    )
    if (explaining) {
        SonoraDialog(
            onDismissRequest = { explaining = false },
            title = { Text(stringResource(PlayerR.string.visualizer_permission_title)) },
            text = { Text(stringResource(PlayerR.string.visualizer_permission_body)) },
            confirmButton = {
                TextButton(onClick = {
                    explaining = false
                    askPermission.launch(Manifest.permission.RECORD_AUDIO)
                }) { Text(stringResource(PlayerR.string.action_continue)) }
            },
            dismissButton = { TextButton(onClick = { explaining = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

/** Barras sobre la parte baja de la portada; suben rápido con cada golpe y bajan suave. */
@Composable
internal fun VisualizerOverlay(modifier: Modifier = Modifier, viewModel: VisualizerViewModel = hiltViewModel()) {
    val bands by viewModel.bands.collectAsStateWithLifecycle()
    val current = bands ?: return
    val levels = remember(current.size) { List(current.size) { Animatable(0f) } }
    current.forEachIndexed { index, target ->
        LaunchedEffect(target) {
            val bar = levels[index]
            if (target > bar.value) bar.snapTo(target) else bar.animateTo(target * DECAY_FLOOR)
        }
    }
    Box(modifier) {
        Canvas(Modifier.matchParentSize()) {
            // Velo abajo para que las barras se vean sobre cualquier portada.
            drawRect(Brush.verticalGradient(SCRIM_START to Color.Transparent, 1f to Color.Black.copy(alpha = SCRIM_ALPHA)))
            val slot = size.width / levels.size
            val barWidth = slot * BAR_FILL
            val maxHeight = size.height * MAX_HEIGHT_FRACTION
            levels.forEachIndexed { index, level ->
                val height = (maxHeight * level.value).coerceAtLeast(barWidth)
                drawRoundRect(
                    color = Color.White.copy(alpha = BAR_ALPHA),
                    topLeft = Offset(index * slot + (slot - barWidth) / 2, size.height - height - barWidth),
                    size = Size(barWidth, height),
                    cornerRadius = CornerRadius(barWidth / 2),
                )
            }
        }
    }
}

private const val BAR_FILL = 0.62f
private const val MAX_HEIGHT_FRACTION = 0.42f
private const val BAR_ALPHA = 0.85f
private const val SCRIM_ALPHA = 0.35f
private const val SCRIM_START = 0.5f

/** Al bajar, no se queda en cero de golpe: cae hasta un poco menos del valor nuevo, como un vúmetro. */
private const val DECAY_FLOOR = 0.9f
