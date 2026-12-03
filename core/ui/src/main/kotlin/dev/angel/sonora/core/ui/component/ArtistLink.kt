package dev.angel.sonora.core.ui.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.format.artistOrUnknown

/**
 * El nombre del artista de una canción, que se puede tocar (pedido del dueño, 29/11: "en todas las canciones, picándole
 * al nombre"): abre su página con sus álbumes y todas sus canciones. Solo el nombre: tocar el resto de la fila sigue
 * reproduciendo. Con varios ("The Weeknd feat. Daft Punk", "A, B & C") primero se elige cuál. [onOpen] por defecto es
 * [LocalTrackActions] (la app lo conecta a la navegación). Con [enabled] en false es solo texto: las canciones que
 * ya tenías en el teléfono traen el artista como venga en sus etiquetas, que a menudo no es el nombre exacto (pedido
 * del dueño, 29/11); las descargadas desde la app sí lo tienen.
 */
@Composable
fun ArtistLink(
    artist: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onOpen: ((String) -> Unit)? = null,
) {
    val actions = LocalTrackActions.current
    val open = onOpen ?: actions::openArtist
    val names = remember(artist) { artistNames(artist) }
    var choosing by remember { mutableStateOf(false) }
    Box(modifier) {
        ExactTouch {
            Text(
                text = artistOrUnknown(artist),
                style = style,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                // Sin enlace, sin toque propio: tocar el nombre hace lo mismo que el resto de la fila (reproducir).
                modifier = if (enabled && names.isNotEmpty()) {
                    Modifier.clickable { if (names.size == 1) open(names.first()) else choosing = true }
                } else {
                    Modifier
                },
            )
        }
        DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
            names.forEach { name ->
                DropdownMenuItem(
                    text = { Text(name) },
                    onClick = {
                        choosing = false
                        open(name)
                    },
                )
            }
        }
    }
}

/** Sin los 48 dp que Compose agrega al toque: tapaban el título de la canción y al tocarlo se abría el artista. */
@Composable
private fun ExactTouch(content: @Composable () -> Unit) {
    val base = LocalViewConfiguration.current
    val exact = remember(base) {
        object : ViewConfiguration by base {
            override val minimumTouchTargetSize: DpSize = DpSize.Zero
        }
    }
    CompositionLocalProvider(LocalViewConfiguration provides exact, content = content)
}

/** Cada artista de "A feat. B", "A, B & C", "A x B" (sin repetir); vacío si no hay artista. */
fun artistNames(artist: String): List<String> =
    artist.split(ARTIST_SEPARATORS).map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }

private val ARTIST_SEPARATORS = Regex("\\s+(?:feat\\.?|ft\\.?|featuring|with|x)\\s+|\\s*[,&]\\s*", RegexOption.IGNORE_CASE)
