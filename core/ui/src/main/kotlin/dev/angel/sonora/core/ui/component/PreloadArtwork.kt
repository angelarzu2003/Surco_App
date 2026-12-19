package dev.angel.sonora.core.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import dev.angel.sonora.core.domain.model.ArtworkUrls

/**
 * Baja por adelantado (a la caché de imágenes) las portadas de lo que todavía no se ve, como la próxima actualización
 * de Inicio: al deslizar aparecen ya cargadas. Cada lista nueva se pide una vez.
 */
@Composable
fun PreloadArtwork(urls: List<String>) {
    val context = LocalPlatformContext.current
    LaunchedEffect(urls) {
        if (urls.isEmpty()) return@LaunchedEffect
        val loader = SingletonImageLoader.get(context)
        urls.forEach { url ->
            // La misma que pedirá Artwork primero (la HD si existe).
            val first = ArtworkUrls.candidates(url).firstOrNull() ?: url
            // Solo al disco: en memoria quedaban en tamaño completo y sacaban de ahí las portadas que sí se ven.
            loader.enqueue(ImageRequest.Builder(context).data(first).memoryCachePolicy(CachePolicy.DISABLED).build())
        }
    }
}
