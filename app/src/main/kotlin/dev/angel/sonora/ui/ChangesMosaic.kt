package dev.angel.sonora.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.angel.sonora.R
import dev.angel.sonora.core.ui.component.rememberMarqueeEnabled
import dev.angel.sonora.core.ui.glass.GlassDefaults
import dev.angel.sonora.core.ui.glass.LocalBackdrop
import dev.angel.sonora.core.ui.performance.LocalEcoMode
import dev.angel.sonora.update.Change
import dev.angel.sonora.update.ExtraChanges
import dev.angel.sonora.update.VersionChanges

/**
 * Los cambios de una versión como un mosaico de cristal sobre manchas de color (diseño elegido por el dueño, 23/12): lo
 * nuevo, cada cosa con su dibujo, y las mejoras y correcciones plegadas. Lo usan el aviso de versión nueva
 * ([UpdateScreen]) y Ajustes. [onClose] null: no se puede cerrar. [more] va al final de la lista y [footer], fijo abajo.
 */
@Composable
internal fun ChangesMosaic(
    version: String,
    subtitle: String,
    changes: VersionChanges,
    onClose: (() -> Unit)?,
    more: @Composable () -> Unit = {},
    footer: (@Composable () -> Unit)? = null,
) {
    val focus = LocalFocusManager.current
    // Si se estaba escribiendo algo, el teclado taparía los botones.
    LaunchedEffect(Unit) { focus.clearFocus() }
    val time = openingTime()
    val backdrop = rememberLayerBackdrop()
    val liveGlass = GlassDefaults.liveGlass()
    val density = LocalDensity.current
    val statusBars = WindowInsets.statusBars
    var bottom by remember { mutableStateOf(0.dp) }
    val sides = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures() }) {
        // Los botones de vidrio refractan el mosaico, así que se graba aparte.
        Box(Modifier.fillMaxSize().then(if (liveGlass) Modifier.layerBackdrop(backdrop) else Modifier).colorBlobs()) {
            val fade = Modifier.fadeEdges(statusBars) { bottom }
            Box(Modifier.fillMaxSize().then(fade).verticalScroll(rememberScrollState()).then(sides)) {
                BoxWithConstraints(
                    Modifier
                        .align(Alignment.TopCenter)
                        .widthIn(max = MAX_WIDTH)
                        .windowInsetsPadding(statusBars)
                        .padding(start = MARGIN, top = TITLE_TOP, end = MARGIN, bottom = bottom + MARGIN),
                ) {
                    val grid = Grid(maxWidth, density.fontScale)
                    Column(verticalArrangement = Arrangement.spacedBy(GAP)) {
                        Title(version, subtitle, closes = onClose != null)
                        changes.news.take(MAX_TILES).let { NewsTiles(it, grid, time) }
                        Groups(changes, grid, bottom)
                        changes.extras.forEach { ExtraTile(it) }
                        more()
                    }
                }
            }
        }
        CompositionLocalProvider(LocalBackdrop provides backdrop.takeIf { liveGlass }) {
            if (onClose != null) {
                GlassPill(
                    onClose,
                    sides.align(Alignment.TopEnd).windowInsetsPadding(statusBars).padding(top = TITLE_TOP, end = MARGIN),
                    inner = Modifier.size(CLOSE),
                ) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.changes_close), tint = INK)
                }
            }
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .onSizeChanged { bottom = with(density) { it.height.toDp() } }
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .then(sides),
                contentAlignment = Alignment.Center,
            ) {
                footer?.let {
                    Box(Modifier.widthIn(max = MAX_WIDTH).padding(start = MARGIN, top = FOOTER_TOP, end = MARGIN, bottom = GAP)) { it() }
                }
            }
        }
    }
}

/**
 * La lista se desvanece antes de la hora ([statusBars]) y de los botones, los suyos y los del teléfono, que miden [covered].
 * Las medidas se leen al dibujar: al abrir la app llegan después de armar la pantalla y el primer cuadro saldría sin ellas.
 */
private fun Modifier.fadeEdges(statusBars: WindowInsets, covered: () -> Dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val clear = Color.Transparent
        val bottom = covered()
        val start = statusBars.getTop(this) / size.height
        val end = 1f - bottom.toPx() / size.height
        val fade = EDGE_FADE.toPx() / size.height
        val stops = if (bottom > 0.dp) {
            arrayOf(start to clear, start + fade to BASE, end to BASE, end + fade to clear)
        } else {
            arrayOf(start to clear, start + fade to BASE)
        }
        drawRect(Brush.verticalGradient(*stops), blendMode = BlendMode.DstIn)
    }

/** Cómo se reparte el ancho: con la letra muy grande o en una pantalla angosta los cuadros van de uno en uno. */
private class Grid(width: Dp, fontScale: Float) {
    val pairs = width / fontScale >= MIN_PAIR_WIDTH

    /** Lo que se escala el dibujo de un cuadro de media fila para ocuparlo. */
    val pictureScale = (((width - GAP) / 2 - TILE_PADDING * 2) / PICTURE.width).coerceIn(MIN_PICTURE, MAX_PICTURE)
}

/** Los dibujos se animan una sola vez al abrir (portadas en abanico, letra, aro) y se quedan quietos. */
@Composable
private fun openingTime(): SceneTime {
    val moving = !LocalEcoMode.current && rememberMarqueeEnabled()
    val time = remember { Animatable(if (moving) 0f else 1f) }
    LaunchedEffect(Unit) { time.animateTo(1f, tween(OPENING_MS, OPENING_DELAY_MS, LinearEasing)) }
    return remember(time) { { time.value } }
}

@Composable
private fun Title(version: String, subtitle: String, closes: Boolean) {
    Column(Modifier.padding(start = 6.dp, end = if (closes) CLOSE + GAP else 6.dp, bottom = 8.dp)) {
        Text(
            stringResource(R.string.changes_title, version),
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.ExtraBold,
            color = INK,
            modifier = Modifier.semantics { heading() },
        )
        Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = INK.copy(alpha = TEXT_ALPHA))
    }
}

/** En qué filas van [count] cuadros: uno a todo lo ancho, dos, uno, dos… y el que quede solo, a todo lo ancho. */
internal fun mosaicRows(count: Int): List<IntRange> = buildList {
    var next = 0
    while (next < count) {
        val tiles = if (size % 2 == 1 && next + 1 < count) 2 else 1
        add(next until next + tiles)
        next += tiles
    }
}

@Composable
private fun NewsTiles(news: List<Change>, grid: Grid, time: SceneTime) {
    mosaicRows(news.size).forEach { row ->
        if (row.count() > 1 && grid.pairs) {
            Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(GAP)) {
                row.forEach { index ->
                    GlassTile(Modifier.weight(1f).fillMaxHeight()) {
                        Picture(ChangePicture.of(news[index]), index, time, grid.pictureScale, Modifier.align(Alignment.CenterHorizontally))
                        Spacer(Modifier.height(12.dp))
                        ChangeText(news[index])
                    }
                }
            }
        } else {
            row.forEach { index -> WideTile(news[index], index, time) }
        }
    }
}

/** A todo lo ancho: el dibujo al lado. "Sigue donde te quedaste", como en Inicio, lo lleva arriba. */
@Composable
private fun WideTile(change: Change, index: Int, time: SceneTime) {
    val picture = ChangePicture.of(change)
    GlassTile {
        if (picture == ChangePicture.RESUME) {
            ResumeBar(time, Modifier.fillMaxWidth())
            Spacer(Modifier.height(14.dp))
            ChangeText(change)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Picture(picture, index, time, WIDE_PICTURE)
                Column(Modifier.weight(1f)) { ChangeText(change) }
            }
        }
    }
}

@Composable
private fun ChangeText(change: Change) {
    change.title?.let { TileTitle(it) }
    Text(
        change.text,
        style = if (change.title == null) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
        fontWeight = if (change.title == null) FontWeight.Medium else null,
        color = INK.copy(alpha = if (change.title == null) 1f else TEXT_ALPHA),
        modifier = Modifier.padding(top = if (change.title == null) 0.dp else 3.dp),
    )
}

@Composable
private fun TileTitle(text: String) = Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = INK)

/** Mejoras y correcciones: con el número a la vista y la lista al tocar. Si son pocas o no hay nada nuevo, ya abiertas. */
@Composable
private fun Groups(changes: VersionChanges, grid: Grid, covered: Dp) {
    val rest = changes.news.drop(MAX_TILES).map { change -> listOfNotNull(change.title, change.text).joinToString(": ") }
    val groups = listOf(
        R.plurals.changes_more to rest,
        R.plurals.changes_improvements to changes.improvements,
        R.plurals.changes_fixes to changes.fixes,
    ).filter { (_, items) -> items.isNotEmpty() }
    val (folded, open) = groups.partition { (_, items) -> changes.news.isNotEmpty() && items.size > MAX_OPEN }
    var shown by rememberSaveable { mutableIntStateOf(0) }
    folded.chunked(if (grid.pairs) 2 else 1).forEach { row ->
        Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(GAP)) {
            row.forEach { (name, items) ->
                CountTile(
                    pluralStringResource(name, items.size, items.size),
                    open = shown == name,
                    onClick = { shown = if (shown == name) 0 else name },
                    Modifier.weight(1f).fillMaxHeight(),
                )
            }
        }
        row.forEach { (name, items) -> UnfoldedTile(shown == name, items, covered) }
    }
    open.forEach { (name, items) ->
        GlassTile {
            TileTitle(pluralStringResource(name, items.size, items.size))
            Spacer(Modifier.height(10.dp))
            Items(items)
        }
    }
}

@Composable
private fun CountTile(title: String, open: Boolean, onClick: () -> Unit, modifier: Modifier) {
    GlassTile(modifier, onClick) {
        Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                TileTitle(title)
                Text(
                    stringResource(if (open) R.string.changes_hide else R.string.changes_show),
                    style = MaterialTheme.typography.bodyMedium,
                    color = INK.copy(alpha = TEXT_ALPHA),
                )
            }
            Icon(Icons.Rounded.ExpandMore, contentDescription = null, Modifier.rotate(if (open) HALF_TURN else 0f), tint = INK)
        }
    }
}

/** La lista que se abre bajo su número. Sube un poco para que se note aunque estuviera al final de la pantalla. */
@Composable
private fun UnfoldedTile(open: Boolean, items: List<String>, covered: Dp) {
    val eco = LocalEcoMode.current
    val requester = remember { BringIntoViewRequester() }
    val peek = with(LocalDensity.current) { (covered + PEEK).toPx() }
    AnimatedVisibility(open, enter = if (eco) EnterTransition.None else fadeIn(), exit = ExitTransition.None) {
        GlassTile(Modifier.bringIntoViewRequester(requester)) { Items(items) }
        LaunchedEffect(Unit) {
            withFrameNanos {}
            requester.bringIntoView(Rect(0f, 0f, 1f, peek))
        }
    }
}

@Composable
private fun Items(items: List<String>) {
    val style = MaterialTheme.typography.bodyLarge
    // A media altura del primer renglón, también con la letra grande.
    val dotTop = with(LocalDensity.current) { (style.lineHeight.toDp() - DOT) / 2 }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items.forEach { item ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.padding(top = dotTop).size(DOT).clip(CircleShape).background(INK.copy(alpha = TEXT_ALPHA)))
                Text(item, style = style, color = INK)
            }
        }
    }
}

@Composable
internal fun ExtraTile(extra: ExtraChanges) = GlassTile {
    TileTitle(extra.title)
    extra.items.forEach {
        Text(it, style = MaterialTheme.typography.bodyMedium, color = INK.copy(alpha = TEXT_ALPHA), modifier = Modifier.padding(top = 4.dp))
    }
}

/** Un cuadro de cristal. No desenfoca lo de atrás: son solo manchas suaves, se vería igual y costaría en cada cuadro. */
@Composable
private fun GlassTile(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(TILE_SHAPE)
            .background(TILE_FILL)
            .border(1.dp, TILE_EDGE, TILE_SHAPE)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(TILE_PADDING),
        content = content,
    )
}

/** Manchas de color muy suaves sobre morado oscuro, quietas: son el fondo que se ve a través del cristal. */
private fun Modifier.colorBlobs(): Modifier = drawWithCache {
    val radius = size.maxDimension * BLOB_RADIUS
    val blobs = BLOBS.map { (color, x, y) ->
        val stops = arrayOf(0f to color, BLOB_CORE to color.copy(alpha = BLOB_CORE_ALPHA), 1f to color.copy(alpha = 0f))
        Brush.radialGradient(*stops, center = Offset(size.width * x, size.height * y), radius = radius)
    }
    onDrawBehind {
        drawRect(BASE)
        blobs.forEach { drawRect(it) }
    }
}

private val BASE = Color(0xFF1D0F3D)

/** Tan oscuros como hace falta para que la letra clara se lea encima (contraste de 4.5 o más), también en el naranja. */
private val BLOBS = listOf(
    Triple(Color(0xFFBC2454), 0.15f, 0.08f),
    Triple(Color(0xFFA84818), 1f, 0.25f),
    Triple(Color(0xFF2952CE), 0f, 0.56f),
    Triple(Color(0xFF9C27B7), 1f, 0.68f),
    Triple(Color(0xFF0C7565), 0.45f, 1.02f),
)
private const val BLOB_RADIUS = 0.36f
private const val BLOB_CORE = 0.45f
private const val BLOB_CORE_ALPHA = 0.72f

private val TILE_SHAPE = RoundedCornerShape(28.dp)
private val TILE_FILL = Brush.linearGradient(listOf(INK.copy(alpha = 0.17f), INK.copy(alpha = 0.05f), INK.copy(alpha = 0.10f)))
private val TILE_EDGE = Brush.linearGradient(listOf(INK.copy(alpha = 0.55f), INK.copy(alpha = 0.12f), INK.copy(alpha = 0.32f)))
private val TILE_PADDING = 18.dp
private const val TEXT_ALPHA = 0.96f
private const val HALF_TURN = 180f
private const val OPENING_MS = 1_800
private const val OPENING_DELAY_MS = 250

/** Más novedades que estas ya no son un mosaico: van plegadas, como las mejoras. */
private const val MAX_TILES = 10
private const val MAX_OPEN = 3
private const val WIDE_PICTURE = 0.74f
private const val MIN_PICTURE = 0.7f
private const val MAX_PICTURE = 1.3f
private val MIN_PAIR_WIDTH = 300.dp
private val MAX_WIDTH = 600.dp
private val MARGIN = 16.dp
private val GAP = 12.dp
private val TITLE_TOP = 18.dp
private val EDGE_FADE = 16.dp
private val CLOSE = 44.dp
private val FOOTER_TOP = 20.dp
private val PEEK = 220.dp
private val DOT = 6.dp
