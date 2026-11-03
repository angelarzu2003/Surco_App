package dev.angel.sonora.core.ui.component

import android.provider.Settings
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.performance.LocalEcoMode
import dev.angel.sonora.core.ui.theme.Dimens
import kotlinx.coroutines.delay

/*
 * Esqueletos de carga: bloques con la forma del contenido que viene (portada, título, subtítulo) que laten suave
 * mientras carga, en lugar de una rueda girando en una pantalla vacía. Con "Quitar animaciones" del teléfono quedan
 * quietos. TalkBack los anuncia una sola vez como "Cargando". Las ruedas se quedan solo donde se mide el avance de
 * una tarea (descargas, escaneo, búsqueda de carátulas).
 */

/** Un bloque del esqueleto con la forma [shape]. */
fun Modifier.skeleton(shape: Shape = RoundedCornerShape(SMALL_CORNER)): Modifier = composed {
    val context = LocalContext.current
    val animate = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f }
    val base = MaterialTheme.colorScheme.onBackground
    if (animate && !LocalEcoMode.current) {
        val pulse = rememberInfiniteTransition(label = "skeleton")
        val alpha by pulse.animateFloat(
            initialValue = LOW_ALPHA,
            targetValue = HIGH_ALPHA,
            animationSpec = infiniteRepeatable(tween(PULSE_MS), RepeatMode.Reverse),
            label = "skeleton-alpha",
        )
        // El latido se lee al dibujar: una lista llena de portadas cargando no se recompone en cada cuadro.
        drawBehind { drawOutline(shape.createOutline(size, layoutDirection, this), base.copy(alpha = alpha)) }
    } else {
        background(base.copy(alpha = LOW_ALPHA), shape)
    }
}

/**
 * Muestra [content] solo si la carga tarda más de [delayMs]: lo que viene de la base del teléfono suele llegar antes y
 * así no parpadea un esqueleto de un instante.
 */
@Composable
fun DelayedSkeleton(modifier: Modifier = Modifier, delayMs: Long = SKELETON_DELAY_MS, content: @Composable () -> Unit) {
    var visible by remember { mutableStateOf(delayMs <= 0) }
    LaunchedEffect(Unit) {
        delay(delayMs)
        visible = true
    }
    if (visible) {
        val loading = stringResource(R.string.a11y_loading)
        Box(modifier.clearAndSetSemantics { contentDescription = loading }) { content() }
    }
}

/** Una fila de canción: portada, título y subtítulo. */
@Composable
fun SkeletonTrackRow(modifier: Modifier = Modifier, titleWidth: Float = 0.6f) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(Dimens.RowArtwork).skeleton(RoundedCornerShape(Dimens.RowArtworkCorner)))
        Spacer(Modifier.width(Dimens.ItemSpacing))
        Column(Modifier.weight(1f)) {
            Box(Modifier.fillMaxWidth(titleWidth).height(LINE_HEIGHT).skeleton())
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth(titleWidth * SUBTITLE_RATIO).height(SMALL_LINE_HEIGHT).skeleton())
        }
    }
}

/** Una lista de canciones cargando (los anchos varían para que no parezca una tabla). */
@Composable
fun SkeletonTrackList(modifier: Modifier = Modifier, rows: Int = DEFAULT_ROWS) {
    DelayedSkeleton(modifier) {
        Column(Modifier.padding(top = 8.dp)) {
            repeat(rows) { SkeletonTrackRow(titleWidth = WIDTHS[it % WIDTHS.size]) }
        }
    }
}

/** Una tarjeta (portada cuadrada y dos líneas), como las de los carruseles de Inicio y Explorar. */
@Composable
fun SkeletonCard(modifier: Modifier = Modifier, size: Dp = Dimens.CardArtwork) {
    Column(modifier.width(size)) {
        Box(Modifier.size(size).skeleton(RoundedCornerShape(Dimens.CardCorner)))
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth(CARD_TITLE).height(LINE_HEIGHT).skeleton())
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth(CARD_SUBTITLE).height(SMALL_LINE_HEIGHT).skeleton())
    }
}

/** Un carrusel cargando: encabezado y tarjetas. */
@Composable
fun SkeletonCarousel(modifier: Modifier = Modifier, withHeader: Boolean = true) {
    Column(modifier.fillMaxWidth()) {
        if (withHeader) {
            Box(
                Modifier
                    .padding(start = Dimens.ScreenPadding, top = 24.dp, bottom = 12.dp)
                    .width(HEADER_WIDTH)
                    .height(HEADER_HEIGHT)
                    .skeleton(),
            )
        }
        Row(
            Modifier.horizontalScroll(rememberScrollState(), enabled = false).padding(horizontal = Dimens.ScreenPadding),
            horizontalArrangement = Arrangement.spacedBy(Dimens.ItemSpacing),
        ) {
            repeat(CAROUSEL_CARDS) { SkeletonCard() }
        }
    }
}

/** Pantalla de inicio cargando: carruseles. */
@Composable
fun SkeletonFeed(modifier: Modifier = Modifier, sections: Int = 2) {
    DelayedSkeleton(modifier) {
        Column { repeat(sections) { SkeletonCarousel() } }
    }
}

/** Encabezado de álbum, artista o lista cargando: portada grande, título y botones; luego sus canciones. */
@Composable
fun SkeletonCollection(modifier: Modifier = Modifier) {
    DelayedSkeleton(modifier) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(16.dp))
            Box(Modifier.size(COVER_SIZE).skeleton(RoundedCornerShape(Dimens.CardCorner)))
            Spacer(Modifier.height(16.dp))
            Box(Modifier.width(COVER_SIZE).height(HEADER_HEIGHT).skeleton())
            Spacer(Modifier.height(8.dp))
            Box(Modifier.width(COVER_SIZE * CARD_SUBTITLE).height(SMALL_LINE_HEIGHT).skeleton())
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(2) { Box(Modifier.width(BUTTON_WIDTH).height(Dimens.MinTouchTarget).skeleton(CircleShape)) }
            }
            Spacer(Modifier.height(8.dp))
            repeat(COLLECTION_ROWS) { SkeletonTrackRow(titleWidth = WIDTHS[it % WIDTHS.size]) }
        }
    }
}

/** Texto (letras, notas) cargando: renglones centrados de distinto largo. */
@Composable
fun SkeletonLines(modifier: Modifier = Modifier, lines: Int = DEFAULT_LINES) {
    DelayedSkeleton(modifier) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            repeat(lines) { Box(Modifier.fillMaxWidth(WIDTHS[(it + 1) % WIDTHS.size]).height(LYRIC_LINE_HEIGHT).skeleton()) }
        }
    }
}

private const val LOW_ALPHA = 0.06f
private const val HIGH_ALPHA = 0.14f
private const val PULSE_MS = 900
private const val SKELETON_DELAY_MS = 150L
private const val SUBTITLE_RATIO = 0.7f
private const val CARD_TITLE = 0.8f
private const val CARD_SUBTITLE = 0.5f
private const val DEFAULT_ROWS = 8
private const val COLLECTION_ROWS = 5
private const val DEFAULT_LINES = 8
private const val CAROUSEL_CARDS = 3
private val WIDTHS = listOf(0.62f, 0.45f, 0.7f, 0.52f, 0.58f, 0.4f)
private val SMALL_CORNER = 6.dp
private val LINE_HEIGHT = 14.dp
private val SMALL_LINE_HEIGHT = 12.dp
private val LYRIC_LINE_HEIGHT = 18.dp
private val HEADER_HEIGHT = 20.dp
private val HEADER_WIDTH = 140.dp
private val COVER_SIZE = 200.dp
private val BUTTON_WIDTH = 130.dp
