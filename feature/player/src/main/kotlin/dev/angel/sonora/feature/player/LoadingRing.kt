package dev.angel.sonora.feature.player

import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * El aro alrededor del botón de pausa mientras la canción carga. Espera un momento antes de salir: casi todas empiezan
 * antes y un destello en cada cambio de canción o salto molestaría.
 */
@Composable
internal fun LoadingRing(loading: Boolean, modifier: Modifier = Modifier) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(loading) {
        if (loading) delay(SHOW_AFTER_MS)
        visible = loading
    }
    if (!visible) return
    val label = stringResource(R.string.player_loading)
    CircularProgressIndicator(
        modifier = modifier.semantics { contentDescription = label },
        color = MaterialTheme.colorScheme.primary,
        trackColor = Color.Transparent,
        strokeWidth = 3.dp,
    )
}

private const val SHOW_AFTER_MS = 400L
