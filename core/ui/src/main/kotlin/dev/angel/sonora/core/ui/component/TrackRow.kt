package dev.angel.sonora.core.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalCanStream
import dev.angel.sonora.core.ui.format.qualityLevelLabel
import dev.angel.sonora.core.ui.format.songDuration
import dev.angel.sonora.core.ui.theme.Dimens

@Composable
fun TrackRow(
    track: Track,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onMoreClick: (() -> Unit)? = null,
    isCurrent: Boolean = false,
    selected: Boolean = false,
    showArtwork: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    // Solo artista y duración: de dónde viene (YouTube, Audius…) no le importa a quien escucha. Está en "Detalles de
    // calidad" del reproductor para quien lo quiera ver.
    // Sin red, lo que no está en el teléfono se ve atenuado (el plan: "las pistas no disponibles aparecen atenuadas").
    val available = LocalCanStream.current || track.playableOffline
    TrackRowLayout(
        title = track.title,
        artist = track.artist,
        // Solo en línea (también lo descargado desde la app): las del teléfono traen el artista de sus etiquetas.
        artistLinkable = track.isRemote,
        duration = songDuration(track.durationMs),
        artworkUri = track.artworkUri,
        quality = track.quality,
        onClick = onClick,
        modifier = modifier,
        onLongClick = onLongClick,
        onMoreClick = onMoreClick,
        isCurrent = isCurrent,
        selected = selected,
        trackNumber = track.trackNumber.takeIf { !showArtwork },
        showArtwork = showArtwork,
        leading = leading,
        trailing = trailing,
        dimmed = !available,
    )
}

/** Resultado de un catálogo en línea, antes de guardarlo: la misma fila que una canción guardada. */
@Composable
fun RemoteTrackRow(track: RemoteTrack, onClick: () -> Unit, modifier: Modifier = Modifier, onMoreClick: (() -> Unit)? = null) {
    TrackRowLayout(
        title = track.title,
        artist = track.artist,
        duration = songDuration(track.durationMs),
        artworkUri = track.artworkUrl,
        quality = QualityLevel.UNKNOWN,
        onClick = onClick,
        modifier = modifier,
        onMoreClick = onMoreClick,
    )
}

@Composable
private fun TrackRowLayout(
    title: String,
    artist: String,
    artistLinkable: Boolean = true,
    duration: String?,
    artworkUri: String?,
    quality: QualityLevel,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onMoreClick: (() -> Unit)? = null,
    isCurrent: Boolean = false,
    selected: Boolean = false,
    trackNumber: Int? = null,
    showArtwork: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    dimmed: Boolean = false,
) {
    // Seleccionada: un velo translúcido (no un bloque sólido), para que el fondo de vidrio se siga viendo.
    val background = if (selected) MaterialTheme.colorScheme.onBackground.copy(alpha = SELECTED_ALPHA) else Color.Transparent
    // TalkBack lee la fila como un solo elemento ("Aftermath, Caravan Palace · 3:06, sonando ahora") y ofrece
    // "Más opciones" como acción de la misma fila, sin tener que buscar el botón.
    val state = when {
        isCurrent -> stringResource(R.string.a11y_now_playing)
        dimmed -> stringResource(R.string.a11y_unavailable_offline)
        else -> null
    }
    val moreLabel = stringResource(R.string.action_more)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(background)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .semantics {
                state?.let { stateDescription = it }
                if (selected) this.selected = true
                onMoreClick?.let { more -> customActions = listOf(CustomAccessibilityAction(moreLabel) { more().let { true } }) }
            }
            // Solo atenuada lleva capa propia: con alpha 1 cada fila de la lista sumaba una capa de dibujo sin efecto.
            .then(if (dimmed) Modifier.alpha(DIMMED_ALPHA) else Modifier)
            .padding(start = Dimens.ScreenPadding, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.invoke()
        if (showArtwork) {
            Artwork(
                model = artworkUri,
                contentDescription = null,
                shape = RoundedCornerShape(Dimens.RowArtworkCorner),
                modifier = Modifier.size(Dimens.RowArtwork),
            )
            Spacer(Modifier.width(Dimens.ItemSpacing))
        } else if (trackNumber != null) {
            Text(
                text = (trackNumber % TRACK_NUMBER_DISC_FACTOR).toString(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(32.dp),
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            // Los nombres largos se deslizan en bucle hasta verse completos.
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.titleMarquee(rememberMarqueeEnabled()),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                QualityBadge(quality)
                // Solo el nombre se toca (abre al artista); el resto de la fila reproduce.
                ArtistLink(
                    artist = artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f, fill = false),
                    enabled = artistLinkable,
                )
                duration?.let {
                    Text(
                        text = " · $it",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
        trailing?.let { content ->
            // Un título largo llegaba pegado a lo de la derecha ("Nile Rodg5.9 MB").
            Spacer(Modifier.width(8.dp))
            content()
        }
        if (onMoreClick != null) {
            IconButton(onClick = onMoreClick) {
                Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.action_more))
            }
        }
    }
}

/** Insignia solo para lo que vale la pena destacar: Hi-Res y sin pérdida. Delineada, sin relleno. */
@Composable
fun QualityBadge(level: QualityLevel, modifier: Modifier = Modifier) {
    if (level != QualityLevel.HI_RES && level != QualityLevel.LOSSLESS) return
    val label = qualityLevelLabel(level) ?: return
    val color = if (level == QualityLevel.HI_RES) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        modifier = modifier
            .padding(end = 6.dp)
            .border(BADGE_BORDER, color.copy(alpha = BADGE_BORDER_ALPHA), MaterialTheme.shapes.extraSmall)
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

/** MediaStore guarda disco × 1000 + pista. */
private const val TRACK_NUMBER_DISC_FACTOR = 1000
private const val SELECTED_ALPHA = 0.08f
private const val DIMMED_ALPHA = 0.38f
private const val BADGE_BORDER_ALPHA = 0.5f
private val BADGE_BORDER = 1.dp
