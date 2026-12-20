package dev.angel.sonora.core.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import dev.angel.sonora.core.domain.model.ArtworkUrls
import kotlinx.coroutines.delay

/**
 * Portada. Mientras se carga late como esqueleto; si no hay imagen o falla, se ve el ícono [placeholder]. Las que ya
 * están en memoria aparecen sin pasar por el esqueleto.
 */
@Composable
fun Artwork(
    model: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.small,
    placeholder: ImageVector = Icons.Rounded.MusicNote,
    fallbacks: List<String> = emptyList(),
) {
    // En línea se pide la versión HD; si no existe, la siguiente (ver ArtworkUrls). Si ninguna carga, las de
    // [fallbacks] (otra canción del mismo artista en Acceso rápido): así no queda el ícono por una imagen caída.
    val candidates = remember(model, fallbacks) {
        (listOfNotNull(model) + fallbacks).flatMap { url -> ArtworkUrls.candidates(url).ifEmpty { listOf(url) } }.distinct()
    }
    // Todo se reinicia con [candidates] (antes solo con [model]): si cambiaban las de respaldo, quedaba el intento viejo.
    var attempt by remember(candidates) { mutableIntStateOf(0) }
    var retries by remember(candidates) { mutableIntStateOf(0) }
    val current = candidates.getOrNull(attempt)
    var status by remember(candidates) { mutableStateOf(if (candidates.isEmpty()) ArtworkStatus.MISSING else ArtworkStatus.LOADING) }
    // Si ninguna cargó (un momento sin red mientras baja una canción), se vuelve a intentar sola, cada vez con más
    // espera. Antes quedaba el ícono para siempre y en Acceso rápido las portadas se iban perdiendo (17/12).
    if (status == ArtworkStatus.MISSING && candidates.isNotEmpty() && retries < MAX_RETRIES) {
        LaunchedEffect(candidates, retries) {
            delay(FIRST_RETRY_MS shl retries)
            attempt = 0
            status = ArtworkStatus.LOADING
            retries++
        }
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .then(if (status == ArtworkStatus.LOADING) Modifier.skeleton(RectangleShape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (status == ArtworkStatus.MISSING) {
            Icon(
                imageVector = placeholder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (current != null) {
            // Con [retries] en la clave, un reintento vuelve a pedir la imagen aunque sea la misma dirección.
            key(retries) {
                AsyncImage(
                    model = current,
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    onLoading = { status = ArtworkStatus.LOADING },
                    onSuccess = { status = ArtworkStatus.SHOWN },
                    onError = {
                        // La HD no existe para esta canción: se prueba la siguiente; sin más, el ícono (y luego otra vez).
                        if (attempt < candidates.lastIndex) attempt++ else status = ArtworkStatus.MISSING
                    },
                )
            }
        }
    }
}

private enum class ArtworkStatus { LOADING, SHOWN, MISSING }

/** Reintentos de una portada que no cargó: a los 3, 6, 12, 24 y 48 s. */
private const val MAX_RETRIES = 5
private const val FIRST_RETRY_MS = 3_000L

/** El collage es de 2×2 portadas. */
private const val COLLAGE_SIDE = 2

/** Collage de hasta 4 portadas para listas (como en YouTube Music). */
@Composable
fun CollageArtwork(
    models: List<String>,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.small,
) {
    if (models.size < COLLAGE_SIDE * COLLAGE_SIDE) {
        Artwork(models.firstOrNull(), contentDescription, modifier, shape)
        return
    }
    Column(modifier.clip(shape)) {
        for (row in 0 until COLLAGE_SIDE) {
            Row(Modifier.fillMaxWidth().weight(1f)) {
                for (col in 0 until COLLAGE_SIDE) {
                    Artwork(
                        model = models[row * COLLAGE_SIDE + col],
                        contentDescription = null,
                        shape = RectangleShape,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
        }
    }
}
