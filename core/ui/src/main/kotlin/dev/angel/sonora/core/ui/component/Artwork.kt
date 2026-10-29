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
import androidx.compose.runtime.getValue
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
) {
    var status by remember(model) { mutableStateOf(if (model == null) ArtworkStatus.MISSING else ArtworkStatus.LOADING) }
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
        if (model != null) {
            AsyncImage(
                model = model,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onLoading = { status = ArtworkStatus.LOADING },
                onSuccess = { status = ArtworkStatus.SHOWN },
                onError = { status = ArtworkStatus.MISSING },
            )
        }
    }
}

private enum class ArtworkStatus { LOADING, SHOWN, MISSING }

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
