package dev.angel.sonora.core.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import dev.angel.sonora.core.domain.model.ArtworkUrls

/**
 * Baja por adelantado (a la caché de imágenes) las portadas de lo que todavía no se ve, como la próxima actualización
 * de Inicio: al deslizar aparecen ya cargadas. Cada lista nueva se pide una vez, del tamaño [side] en que se verá.
 */
@Composable
fun PreloadArtwork(urls: List<String>, side: Dp) {
    val context = LocalPlatformContext.current
    val px = with(LocalDensity.current) { side.roundToPx() }
    LaunchedEffect(urls, px) {
        if (urls.isEmpty()) return@LaunchedEffect
        val loader = SingletonImageLoader.get(context)
        urls.forEach { url ->
            // La misma que pedirá Artwork primero (ArtworkSizeInterceptor la achica igual en los dos).
            val first = ArtworkUrls.candidates(url).firstOrNull() ?: url
            // Solo al disco: en memoria quedaban en tamaño completo y sacaban de ahí las portadas que sí se ven.
            loader.enqueue(ImageRequest.Builder(context).data(first).size(px).memoryCachePolicy(CachePolicy.DISABLED).build())
        }
    }
}
