package dev.angel.sonora.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.angel.sonora.R
import dev.angel.sonora.core.ui.actions.withTouch
import dev.angel.sonora.core.ui.component.SurcoMark
import dev.angel.sonora.core.ui.component.rememberMarqueeEnabled
import dev.angel.sonora.core.ui.glass.GlassDefaults
import dev.angel.sonora.core.ui.glass.GlassWeight
import dev.angel.sonora.core.ui.glass.LocalBackdrop
import dev.angel.sonora.core.ui.glass.interactionStates
import dev.angel.sonora.core.ui.glass.liquidGlass
import dev.angel.sonora.core.ui.glass.rememberPressProgress
import dev.angel.sonora.core.ui.performance.LocalEcoMode
import kotlin.math.absoluteValue
import kotlinx.coroutines.launch

/**
 * Lo nuevo, en cinco páginas que se deslizan: cada una enseña la función con un dibujo animado (sin red ni canciones, así
 * que también sirve recién instalada). De la última sale el paseo por la app ([onGuide], ver [GuidedTour]). Atrás vuelve
 * una página y en la primera lo cierra. [startAtEnd]: se volvió del paseo.
 */
@Composable
internal fun WhatsNewTour(startAtEnd: Boolean, onGuide: () -> Unit, onSkip: () -> Unit) {
    val pager = rememberPagerState(if (startAtEnd) TourPage.entries.lastIndex else 0) { TourPage.entries.size }
    val scope = rememberCoroutineScope()
    val moving = !LocalEcoMode.current && rememberMarqueeEnabled()
    val goTo: (Int) -> Unit = { page ->
        scope.launch { if (moving) pager.animateScrollToPage(page) else pager.scrollToPage(page) }
    }
    BackHandler { if (pager.currentPage > 0) goTo(pager.currentPage - 1) else onSkip() }
    val backdrop = rememberLayerBackdrop()
    val liveGlass = GlassDefaults.liveGlass()
    Box(Modifier.fillMaxSize()) {
        // El botón de vidrio refracta la página, así que la página se graba aparte.
        Box(Modifier.fillMaxSize().then(if (liveGlass) Modifier.layerBackdrop(backdrop) else Modifier).tourBackground(pager)) {
            HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { index ->
                val page = TourPage.entries[index]
                val running = index == pager.currentPage || index == pager.settledPage
                PageBody(
                    page,
                    rememberSceneTime(page, moving, running),
                    Modifier
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(top = HEADER, bottom = FOOTER)
                        .then(if (moving) Modifier.pageMotion(pager, index) else Modifier),
                )
            }
        }
        CompositionLocalProvider(LocalBackdrop provides backdrop.takeIf { liveGlass }) {
            val last = pager.currentPage == TourPage.entries.lastIndex
            TourHeader(onSkip, Modifier.align(Alignment.TopCenter))
            TourFooter(
                pager,
                moving,
                last,
                onNext = { if (last) onGuide() else goTo(pager.currentPage + 1) },
                Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@Composable
private fun TourHeader(onSkip: () -> Unit, modifier: Modifier) {
    Row(
        modifier.fillMaxWidth().statusBarsPadding().heightIn(min = HEADER).padding(start = 24.dp, end = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SurcoMark(Modifier.size(22.dp), color = INK)
        Text(
            stringResource(R.string.tour_header),
            style = MaterialTheme.typography.titleSmall,
            color = INK,
            modifier = Modifier.weight(1f),
        )
        GlassPill(onSkip, INK.copy(alpha = SKIP_ALPHA), Modifier.heightIn(min = SKIP_HEIGHT).padding(horizontal = 18.dp, vertical = 6.dp)) {
            Text(stringResource(R.string.tour_skip), style = MaterialTheme.typography.labelLarge, color = INK)
        }
    }
}

@Composable
private fun TourFooter(pager: PagerState, moving: Boolean, last: Boolean, onNext: () -> Unit, modifier: Modifier) {
    Row(
        modifier.fillMaxWidth().navigationBarsPadding().heightIn(min = FOOTER).padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Dots(pager.currentPage, moving)
        NextButton(stringResource(if (last) R.string.tour_see else R.string.tour_next), withTouch(action = onNext))
    }
}

/** Vidrio blanco con letra oscura en todos los temas: el fondo del recorrido no cambia con el tema. */
@Composable
private fun NextButton(text: String, onClick: () -> Unit) {
    val inner = Modifier.heightIn(min = BUTTON_HEIGHT).padding(horizontal = 28.dp, vertical = 8.dp)
    GlassPill(onClick, Color.White.copy(alpha = BUTTON_ALPHA), inner) {
        Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = BUTTON_INK)
    }
}

/** Botón de vidrio líquido con su propio velo ([fill]); [inner] mide lo de adentro. */
@Composable
private fun GlassPill(onClick: () -> Unit, fill: Color, inner: Modifier, content: @Composable () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val press = rememberPressProgress(interaction)
    Box(
        Modifier
            .minimumInteractiveComponentSize()
            .interactionStates(interaction, CircleShape)
            .liquidGlass(CircleShape, GlassWeight.Control, Color.Transparent, fill, press)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .then(inner),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** Un punto por página; el de la actual se alarga. */
@Composable
private fun Dots(current: Int, moving: Boolean) {
    val description = stringResource(R.string.tour_page, current + 1, TourPage.entries.size)
    Row(
        Modifier.clearAndSetSemantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        TourPage.entries.indices.forEach { index ->
            val width by animateDpAsState(if (index == current) DOT_CURRENT else DOT, if (moving) spring() else snap(), label = "punto")
            Box(Modifier.width(width).height(DOT).clip(CircleShape).background(INK.copy(alpha = if (index == current) 1f else DOT_ALPHA)))
        }
    }
}

/** Dibujo arriba y texto abajo; con el teléfono acostado, uno al lado del otro. */
@Composable
private fun PageBody(page: TourPage, time: SceneTime, modifier: Modifier) {
    BoxWithConstraints(modifier.fillMaxSize().padding(horizontal = 24.dp)) {
        if (maxWidth > maxHeight) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Stage(page, time, Modifier.weight(1f).fillMaxHeight())
                Spacer(Modifier.width(24.dp))
                PageText(page, TextAlign.Start, Modifier.weight(1f))
            }
        } else {
            val textLimit = maxHeight * TEXT_SHARE
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Stage(page, time, Modifier.weight(1f).fillMaxWidth())
                Spacer(Modifier.height(20.dp))
                // Con letra muy grande el texto se desplaza y el dibujo sigue a la vista.
                PageText(page, TextAlign.Center, Modifier.heightIn(max = textLimit))
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun PageText(page: TourPage, align: TextAlign, modifier: Modifier) {
    Column(
        modifier.widthIn(max = MAX_TEXT).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            stringResource(page.title),
            style = MaterialTheme.typography.headlineMedium.copy(lineBreak = LineBreak.Heading),
            fontWeight = FontWeight.Bold,
            color = INK,
            textAlign = align,
            modifier = Modifier.fillMaxWidth().semantics { heading() },
        )
        Text(
            stringResource(page.text),
            // Renglones parejos: sin una palabra sola al final.
            style = MaterialTheme.typography.bodyLarge.copy(lineBreak = LineBreak.Heading),
            color = INK.copy(alpha = TEXT_ALPHA),
            textAlign = align,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** El dibujo mide siempre lo mismo ([STAGE]) y se escala entero al sitio que haya. Es decorativo: TalkBack lee el texto. */
@Composable
private fun Stage(page: TourPage, time: SceneTime, modifier: Modifier) {
    BoxWithConstraints(modifier.clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        val scale = minOf(maxWidth / STAGE, maxHeight / STAGE, MAX_STAGE_SCALE)
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density * scale, fontScale = 1f)) {
            Box(Modifier.size(STAGE)) {
                when (page) {
                    TourPage.HOME -> HomeScene(time)
                    TourPage.PLAYER -> PlayerScene(time)
                    TourPage.LYRICS -> LyricsScene(time)
                    TourPage.YEAR -> YearScene(time)
                    TourPage.WIDGET -> WidgetScene(time)
                }
            }
        }
    }
}

/** De 0 a 1 en bucle mientras la página está a la vista; antes de llegar, el principio de la escena. */
@Composable
private fun rememberSceneTime(page: TourPage, moving: Boolean, running: Boolean): SceneTime {
    if (!moving) return remember(page) { { page.pose } }
    if (!running) return remember { { 0f } }
    val transition = rememberInfiniteTransition(label = "escena")
    val time = transition.animateFloat(0f, 1f, infiniteRepeatable(tween(page.loopMs, easing = LinearEasing)), label = "momento")
    return remember(time) { { time.value } }
}

/** El degradado pasa de una página a la otra siguiendo el dedo (solo se redibuja, sin recomponer). */
private fun Modifier.tourBackground(pager: PagerState): Modifier = drawBehind {
    val position = (pager.currentPage + pager.currentPageOffsetFraction).coerceIn(0f, TourPage.entries.lastIndex.toFloat())
    val from = TourPage.entries[position.toInt()]
    val to = TourPage.entries[(position.toInt() + 1).coerceAtMost(TourPage.entries.lastIndex)]
    val fraction = position - position.toInt()
    drawRect(Brush.verticalGradient(listOf(lerp(from.top, to.top, fraction), lerp(from.bottom, to.bottom, fraction))))
}

/** La página que se va se encoge y se apaga un poco. */
private fun Modifier.pageMotion(pager: PagerState, index: Int): Modifier = graphicsLayer {
    val away = (pager.currentPage - index + pager.currentPageOffsetFraction).absoluteValue.coerceAtMost(1f)
    val scale = 1f - AWAY_SHRINK * away
    scaleX = scale
    scaleY = scale
    alpha = 1f - AWAY_FADE * away
}

/** Hora y batería en blanco mientras dura lo nuevo: con el tema claro eran oscuras sobre el degradado y sobre el velo. */
@Composable
internal fun LightBarIcons() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        val status = bars.isAppearanceLightStatusBars
        val navigation = bars.isAppearanceLightNavigationBars
        bars.isAppearanceLightStatusBars = false
        bars.isAppearanceLightNavigationBars = false
        onDispose {
            bars.isAppearanceLightStatusBars = status
            bars.isAppearanceLightNavigationBars = navigation
        }
    }
}

internal val INK = Color(0xFFF7F7FA)
private val BUTTON_INK = Color(0xFF1B1B26)
private val HEADER = 56.dp
private val FOOTER = 80.dp
private val BUTTON_HEIGHT = 52.dp
private const val BUTTON_ALPHA = 0.88f
private val SKIP_HEIGHT = 40.dp
private const val SKIP_ALPHA = 0.16f
private val DOT = 8.dp
private val DOT_CURRENT = 24.dp
private val MAX_TEXT = 480.dp
internal val STAGE = 300.dp
private const val MAX_STAGE_SCALE = 1.5f
private const val TEXT_SHARE = 0.5f
private const val DOT_ALPHA = 0.4f
private const val TEXT_ALPHA = 0.88f
private const val AWAY_SHRINK = 0.12f
private const val AWAY_FADE = 0.6f
