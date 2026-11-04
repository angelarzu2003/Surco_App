package dev.angel.sonora.feature.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.SonoraDialog
import dev.angel.sonora.core.ui.theme.Hsl
import dev.angel.sonora.core.ui.theme.PastelColors
import dev.angel.sonora.core.ui.theme.PastelPresets
import dev.angel.sonora.feature.settings.R as SettingsR
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** Combinaciones del tema Rosa y "Tu color" (rueda de color). */
@Composable
internal fun PalettePicker(selected: String, customColor: Int?, onSelect: (String) -> Unit, onCustom: (Int) -> Unit) {
    var choosingColor by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(
            stringResource(SettingsR.string.settings_palette),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PastelPresets.all.forEach { preset ->
                val label = stringResource(preset.label)
                PaletteOption(label, selected == preset.id, onClick = { onSelect(preset.id) }) {
                    // Mitad rosa base, mitad su acompañante.
                    Canvas(Modifier.size(DOT_SIZE)) {
                        drawArc(preset.base, START_ANGLE, HALF_TURN, useCenter = true)
                        drawArc(preset.companion, START_ANGLE + HALF_TURN, HALF_TURN, useCenter = true)
                    }
                }
            }
            PaletteOption(stringResource(SettingsR.string.palette_custom), selected == PastelPresets.CUSTOM, onClick = {
                choosingColor =
                    true
            }) {
                Box(Modifier.size(DOT_SIZE).background(Brush.sweepGradient(HUES), CircleShape))
            }
        }
    }
    if (choosingColor) {
        ColorWheelDialog(
            initial = customColor?.let { Color(it) } ?: PastelPresets.byId(PastelPresets.DEFAULT).base,
            onDismiss = { choosingColor = false },
            onConfirm = {
                choosingColor = false
                onCustom(it.toArgb())
            },
        )
    }
}

@Composable
private fun PaletteOption(label: String, selected: Boolean, onClick: () -> Unit, dot: @Composable () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(OPTION_WIDTH)
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .semantics {
                role = Role.RadioButton
                this.selected = selected
            }
            .padding(vertical = 4.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            val ring = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
            Box(Modifier.clip(CircleShape).border(if (selected) 3.dp else 1.dp, ring, CircleShape)) { dot() }
            if (selected) {
                Icon(
                    Icons.Rounded.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(22.dp).background(MaterialTheme.colorScheme.primary, CircleShape).padding(3.dp),
                )
            }
        }
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center,
            maxLines = 2,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** Rueda de tonos (ángulo = tono, distancia al centro = saturación) y un control de intensidad. */
@Composable
private fun ColorWheelDialog(initial: Color, onDismiss: () -> Unit, onConfirm: (Color) -> Unit) {
    val start = remember(initial) { Hsl.of(initial) }
    var hue by remember { mutableFloatStateOf(start.hue) }
    var saturation by remember { mutableFloatStateOf(start.saturation) }
    var lightness by remember { mutableFloatStateOf(start.lightness.coerceIn(MIN_LIGHTNESS, MAX_LIGHTNESS)) }
    val chosen = Hsl(hue, saturation, lightness).color
    val preview = remember(chosen) { PastelColors.fromCustom(chosen).scheme }
    val wheelLabel = stringResource(SettingsR.string.palette_wheel)

    SonoraDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(SettingsR.string.palette_custom_title)) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ColorWheel(
                    hue = hue,
                    saturation = saturation,
                    onChange = { h, s ->
                        hue = h
                        saturation = s
                    },
                    modifier = Modifier.fillMaxWidth().aspectRatio(1f).semantics { contentDescription = wheelLabel },
                )
                Text(stringResource(SettingsR.string.palette_intensity), style = MaterialTheme.typography.labelLarge)
                Slider(value = lightness, onValueChange = { lightness = it }, valueRange = MIN_LIGHTNESS..MAX_LIGHTNESS)
                // Cómo queda: fondo, vidrio, acento y acompañante.
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(preview.background, preview.surfaceContainerLow, preview.primary, preview.tertiaryContainer).forEach {
                        Box(Modifier.size(PREVIEW_SIZE).background(it, CircleShape).border(1.dp, preview.outline, CircleShape))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(chosen) }) { Text(stringResource(SettingsR.string.action_apply)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun ColorWheel(hue: Float, saturation: Float, onChange: (Float, Float) -> Unit, modifier: Modifier = Modifier) {
    fun pick(position: Offset, width: Float, height: Float) {
        val center = Offset(width / 2, height / 2)
        val radius = min(width, height) / 2
        val dx = position.x - center.x
        val dy = position.y - center.y
        val angle = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
        onChange((angle + FULL_TURN) % FULL_TURN, (hypot(dx, dy) / radius).coerceIn(0f, 1f))
    }
    Canvas(
        modifier
            .pointerInput(Unit) { detectTapGestures { pick(it, size.width.toFloat(), size.height.toFloat()) } }
            .pointerInput(Unit) {
                detectDragGestures { change, _ -> pick(change.position, size.width.toFloat(), size.height.toFloat()) }
            },
    ) {
        val radius = size.minDimension / 2
        // Tonos alrededor (0° = rojo a la derecha, en el sentido del reloj) y blanco hacia el centro.
        drawCircle(Brush.sweepGradient(HUES), radius)
        drawCircle(Brush.radialGradient(listOf(Color.White, Color.White.copy(alpha = 0f)), center, radius), radius)
        val angle = Math.toRadians(hue.toDouble())
        val marker = Offset(center.x + cos(angle).toFloat() * radius * saturation, center.y + sin(angle).toFloat() * radius * saturation)
        drawCircle(Hsl(hue, saturation, HALF).color, MARKER_RADIUS.toPx(), marker)
        drawCircle(Color.White, MARKER_RADIUS.toPx(), marker, style = Stroke(MARKER_STROKE.toPx()))
        drawCircle(Color.Black.copy(alpha = MARKER_SHADOW_ALPHA), MARKER_RADIUS.toPx() + MARKER_STROKE.toPx(), marker, style = Stroke(1f))
    }
}

private val HUES = listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)
private val DOT_SIZE = 52.dp
private val OPTION_WIDTH = 72.dp
private val PREVIEW_SIZE = 36.dp
private val MARKER_RADIUS = 12.dp
private val MARKER_STROKE = 3.dp
private const val MARKER_SHADOW_ALPHA = 0.35f
private const val START_ANGLE = 135f
private const val HALF_TURN = 180f
private const val FULL_TURN = 360f
private const val HALF = 0.5f

/** Intensidad: de rosa medio (más color) a pastel muy claro. */
private const val MIN_LIGHTNESS = 0.6f
private const val MAX_LIGHTNESS = 0.92f
