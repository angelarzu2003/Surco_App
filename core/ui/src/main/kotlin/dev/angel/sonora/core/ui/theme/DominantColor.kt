package dev.angel.sonora.core.ui.theme

import android.util.LruCache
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

/** Color dominante de la portada (Palette sobre una miniatura): el degradado del reproductor y la tarjeta de Inicio. */
@Composable
fun rememberDominantColor(model: String?, fallback: Color, darkTheme: Boolean): Color {
    // Modo Eco: sin leer la portada ni calcular su paleta cada que cambia la canción.
    if (LocalEcoMode.current) return fallback
    val context = LocalContext.current
    // La que ya se calculó sale desde el primer cuadro: al volver a Inicio la tarjeta aparecía gris un instante.
    var color by remember { mutableStateOf(model?.let { known[it to darkTheme] } ?: fallback) }

    LaunchedEffect(model, darkTheme) {
        if (model == null) {
            color = fallback
            return@LaunchedEffect
        }
        known[model to darkTheme]?.let {
            color = it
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
            swatch?.let { Color(it.rgb) }?.also { known.put(model to darkTheme, it) } ?: fallback
        }
    }
    val animated by animateColorAsState(color, animationSpec = tween(COLOR_ANIMATION_MS), label = "dominant")
    return animated
}

/** Los colores de las últimas portadas, por tema. */
private val known = LruCache<Pair<String, Boolean>, Color>(KNOWN_COLORS)
private const val KNOWN_COLORS = 64
private const val PALETTE_SAMPLE_PX = 128
private const val COLOR_ANIMATION_MS = 300
