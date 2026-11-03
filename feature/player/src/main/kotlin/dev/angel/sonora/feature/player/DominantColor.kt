package dev.angel.sonora.feature.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import dev.angel.sonora.core.ui.performance.LocalEcoMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Color dominante de la portada para el degradado del reproductor (Palette sobre una miniatura). */
@Composable
internal fun rememberDominantColor(model: String?, fallback: Color, darkTheme: Boolean): Color {
    // Modo Eco: sin leer la portada ni calcular su paleta cada que cambia la canción.
    if (LocalEcoMode.current) return fallback
    val context = LocalContext.current
    var color by remember { mutableStateOf(fallback) }

    LaunchedEffect(model, darkTheme) {
        if (model == null) {
            color = fallback
            return@LaunchedEffect
        }
        val request = ImageRequest.Builder(context)
            .data(model)
            .allowHardware(false)
            .size(PALETTE_SAMPLE_PX)
            .build()
        val bitmap = (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()
        color = if (bitmap == null) {
            fallback
        } else {
            val palette = withContext(Dispatchers.Default) { Palette.from(bitmap).generate() }
            // El tono debe contrastar con el texto del tema: oscuro con tema oscuro, claro con tema claro.
            val swatch = if (darkTheme) {
                palette.darkVibrantSwatch ?: palette.darkMutedSwatch ?: palette.dominantSwatch
            } else {
                palette.lightVibrantSwatch ?: palette.lightMutedSwatch ?: palette.dominantSwatch
            }
            swatch?.let { Color(it.rgb) } ?: fallback
        }
    }
    val animated by animateColorAsState(color, animationSpec = tween(COLOR_ANIMATION_MS), label = "dominant")
    return animated
}

private const val PALETTE_SAMPLE_PX = 128
private const val COLOR_ANIMATION_MS = 300
