package dev.angel.sonora.feature.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.angel.sonora.core.domain.model.PlaybackProgress
import dev.angel.sonora.core.ui.actions.withTouch
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.component.drawSurcoProgress
import dev.angel.sonora.core.ui.flight.LocalArtworkFlight
import dev.angel.sonora.core.ui.flight.flightSpot
import dev.angel.sonora.core.ui.format.artistOrUnknown
import dev.angel.sonora.core.ui.format.formatDuration
import dev.angel.sonora.core.ui.glass.GlassDefaults
import dev.angel.sonora.core.ui.glass.GlassWeight
import dev.angel.sonora.core.ui.glass.LocalBackdrop
import dev.angel.sonora.core.ui.glass.interactionStates
import dev.angel.sonora.core.ui.glass.liquidGlass
import dev.angel.sonora.core.ui.glass.rememberPressProgress
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.core.ui.theme.rememberDominantColor
import kotlinx.coroutines.flow.Flow

/**
 * "Sigue donde te quedaste": la canción en pausa, en una tarjeta baja con el color de su portada. El aro de ▶
 * dice por dónde ibas. Tocar la tarjeta abre el reproductor.
 */
@Composable
internal fun ResumeCard(song: ResumeSong, progress: Flow<PlaybackProgress>, onResume: () -> Unit, onOpen: () -> Unit) {
    val played by progress.collectAsStateWithLifecycle(PlaybackProgress())
    val seed = rememberDominantColor(song.artworkUri, fallback = ResumeColors.Neutral, darkTheme = true)
    val colors = remember(seed) { ResumeColors.from(seed) }
    // El vidrio de ▶ refracta la tarjeta, no el fondo de la app.
    val backdrop = rememberLayerBackdrop()
    val liveGlass = GlassDefaults.liveGlass()
    val shape = RoundedCornerShape(Dimens.GlassCorner)
    Box(
        Modifier
            .padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp)
            .widthIn(max = MAX_WIDTH)
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClickLabel = stringResource(R.string.home_resume_open), onClick = onOpen),
    ) {
        Canvas(Modifier.matchParentSize().then(if (liveGlass) Modifier.layerBackdrop(backdrop) else Modifier)) {
            drawRect(Brush.linearGradient(listOf(colors.top, colors.bottom), Offset.Zero, Offset(size.width, size.height)))
        }
        CompositionLocalProvider(LocalBackdrop provides backdrop.takeIf { liveGlass }) {
            Row(
                Modifier.padding(CARD_PADDING),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ResumeCover(song.artworkUri)
                ResumeTexts(song, played, Modifier.weight(1f))
                ResumeButton(played.fraction, withTouch(action = onResume))
            }
        }
    }
}

@Composable
private fun ResumeCover(artworkUri: String?) {
    val flight = LocalArtworkFlight.current
    val corner = with(LocalDensity.current) { COVER_CORNER.toPx() }
    val shape = RoundedCornerShape(COVER_CORNER)
    Artwork(
        artworkUri,
        contentDescription = null,
        modifier = Modifier
            .size(COVER)
            .then(if (flight == null) Modifier else Modifier.flightSpot(corner) { flight.hero = it })
            .graphicsLayer { alpha = flight?.heroAlpha ?: 1f }
            .shadow(COVER_SHADOW, shape),
        shape = shape,
    )
}

@Composable
private fun ResumeTexts(song: ResumeSong, played: PlaybackProgress, modifier: Modifier) {
    // Menos de un segundo es "ya terminó": decía "quedan 0:00".
    val left = (played.durationMs - played.positionMs).takeIf { played.durationMs > 0 && it >= ONE_SECOND_MS }
    val artist = artistOrUnknown(song.artist)
    Column(modifier) {
        Text(
            stringResource(R.string.home_resume),
            style = MaterialTheme.typography.labelLarge,
            color = Color.White.copy(alpha = SOFT_TEXT),
            // En un teléfono angosto se partía en dos renglones y la tarjeta crecía: se achica un poco.
            autoSize = TextAutoSize.StepBased(MIN_LABEL_SP.sp, MaterialTheme.typography.labelLarge.fontSize, LABEL_STEP_SP.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            song.title,
            style = MaterialTheme.typography.titleLarge,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            if (left == null) artist else stringResource(R.string.home_resume_left, artist, formatDuration(left)),
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = SOFT_TEXT),
            // Con letra grande no cabe en una y se perdía justo lo que falta.
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** ▶ de vidrio dentro del surco de afuera del logo, que se llena hasta donde ibas. */
@Composable
private fun ResumeButton(fraction: Float, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val press = rememberPressProgress(interaction)
    // Sin vidrio (Modo Eco) no va el velo del tema: en Rosa y Claro taparía el ▶ blanco; la tarjeta siempre es oscura.
    val tint = if (LocalBackdrop.current == null) Color.Transparent else Color.Unspecified
    // El vidrio de los temas claros ya es blanquecino: con otro velo blanco encima, el ▶ blanco casi no se distinguía.
    val veil = if (LocalBackdrop.current == null || GlassDefaults.isDark()) BUTTON_FILL else 0f
    Box(Modifier.size(RING), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            drawSurcoProgress(fraction, RING_STROKE.toPx(), track = Color.White.copy(alpha = RING_TRACK), color = Color.White)
        }
        Box(
            Modifier
                .size(BUTTON)
                .interactionStates(interaction, CircleShape)
                .liquidGlass(CircleShape, GlassWeight.Control, tint, Color.White.copy(alpha = veil), press)
                .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.PlayArrow, stringResource(R.string.home_resume_play), Modifier.size(BUTTON_ICON), tint = Color.White)
        }
    }
}

private val MAX_WIDTH = 560.dp
private val CARD_PADDING = 14.dp
private val COVER = 76.dp
private val COVER_CORNER = 14.dp
private val COVER_SHADOW = 6.dp
private val RING = 60.dp
private val RING_STROKE = 3.5.dp
private const val ONE_SECOND_MS = 1_000L
private const val RING_TRACK = 0.28f
private val BUTTON = 48.dp
private val BUTTON_ICON = 28.dp
private const val BUTTON_FILL = 0.2f
private const val SOFT_TEXT = 0.88f
private const val MIN_LABEL_SP = 10
private const val LABEL_STEP_SP = 0.5f
