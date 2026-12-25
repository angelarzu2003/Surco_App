package dev.angel.sonora.feature.home.holidays

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.ui.glass.GlassDefaults
import kotlin.math.sin
import kotlin.random.Random

/**
 * Nieve que cae una vez sobre Inicio y se acaba sola: sin fin, cada cuadro volvería a dibujar el vidrio de encima (batería).
 * No estorba: los toques pasan a lo de abajo.
 */
@Composable
internal fun Snowfall(onDone: () -> Unit, modifier: Modifier = Modifier) {
    val flakes = remember { List(FLAKES) { Flake(Random) } }
    // Sobre un tema claro la nieve blanca no se vería.
    val color = if (GlassDefaults.isDark()) Color.White else ICE
    var seconds by remember { mutableFloatStateOf(0f) }
    val done by rememberUpdatedState(onDone)
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (seconds < SNOW_SECONDS) withFrameNanos { seconds = (it - start) / NANOS_PER_SECOND }
        done()
    }
    Canvas(modifier.fillMaxSize()) {
        val fade = ((SNOW_SECONDS - seconds) / FADE_SECONDS).coerceIn(0f, 1f)
        flakes.forEach { flake ->
            val y = flake.height(seconds)
            if (y !in VISIBLE) return@forEach
            val center = Offset(flake.across(seconds) * size.width, y * size.height)
            val radius = (MIN_RADIUS + (MAX_RADIUS - MIN_RADIUS) * flake.nearness).dp.toPx()
            val alpha = (MIN_ALPHA + (MAX_ALPHA - MIN_ALPHA) * flake.nearness) * fade
            drawCircle(color, radius * HALO, center, alpha * HALO_ALPHA)
            drawCircle(color, radius, center, alpha)
        }
    }
}

/** Un copo. Los cercanos ([nearness] → 1) son más grandes, más blancos y caen más rápido; todos empiezan arriba, fuera de la vista. */
private class Flake(random: Random) {
    val nearness = random.nextFloat().let { it * it }
    private val x = random.nextFloat()
    private val startY = -random.nextFloat() * START_SPREAD
    private val speed = MIN_SPEED + (MAX_SPEED - MIN_SPEED) * nearness
    private val sway = random.nextFloat() * MAX_SWAY
    private val rhythm = 0.5f + random.nextFloat()
    private val phase = random.nextFloat() * TURN

    fun height(seconds: Float) = startY + seconds * speed

    fun across(seconds: Float) = x + sway * sin(phase + seconds * rhythm)
}

private val ICE = Color(0xFF8DB7DB)
private val VISIBLE = -0.05f..1.05f
private const val FLAKES = 90
private const val SNOW_SECONDS = 14f
private const val FADE_SECONDS = 3f
private const val NANOS_PER_SECOND = 1_000_000_000f
private const val MIN_RADIUS = 1.2f
private const val MAX_RADIUS = 4f
private const val MIN_ALPHA = 0.35f
private const val MAX_ALPHA = 0.9f
private const val HALO = 1.9f
private const val HALO_ALPHA = 0.22f
private const val START_SPREAD = 1.4f
private const val MIN_SPEED = 0.09f
private const val MAX_SPEED = 0.24f
private const val MAX_SWAY = 0.035f
private const val TURN = 6.283f
