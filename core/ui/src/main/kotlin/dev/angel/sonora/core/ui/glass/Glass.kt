package dev.angel.sonora.core.ui.glass

import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import dev.angel.sonora.core.ui.performance.LocalEcoMode
import dev.angel.sonora.core.ui.theme.LocalPastelColors
import dev.angel.sonora.core.ui.theme.LocalPastelTheme

/**
 * Vidrio líquido (estilo Liquid Glass / OriginOS): el contenido de la app se registra como "backdrop" y los
 * controles flotantes lo redibujan con desenfoque, vibrancia, refracción en los bordes y un reflejo especular.
 * Va solo en controles y navegación; el contenido (listas, tarjetas) no lleva vidrio.
 */
val LocalBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/** Alto que ocupan la barra de navegación y el mini reproductor flotantes, para que las listas no queden tapadas. */
val LocalFloatingBarsPadding = compositionLocalOf { 0.dp }

/** Cuánto vidrio lleva un elemento: las barras son más gruesas (más refracción) que los botones. */
enum class GlassWeight(val blur: Dp, val refractionHeight: Dp, val refractionAmount: Dp, val surfaceAlpha: Float) {
    /** Barra de navegación, mini reproductor, cápsula de controles. */
    Bar(blur = 12.dp, refractionHeight = 24.dp, refractionAmount = 24.dp, surfaceAlpha = 0.70f),

    /** Botones y chips. */
    Control(blur = 2.dp, refractionHeight = 12.dp, refractionAmount = 24.dp, surfaceAlpha = 0.40f),
}

object GlassDefaults {
    /** Android 12+ difumina en tiempo real; la refracción (lente) necesita Android 13+. */
    @get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S)
    val blurSupported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    /**
     * Si la pantalla graba su contenido como fuente del vidrio. Es lo más caro de la app (cada cuadro de desplazamiento se
     * dibuja de más): sin desenfoque que mostrar o en Modo Eco no se paga.
     */
    @Composable
    @ReadOnlyComposable
    fun liveGlass(): Boolean = blurSupported && !LocalEcoMode.current

    private const val HALF_LUMINANCE = 0.5f
    private const val FALLBACK_ALPHA = 0.90f
    private const val SHADOW_ALPHA_DARK = 0.30f
    private const val SHADOW_ALPHA_LIGHT = 0.10f
    private val DarkSurface = Color(0xFF121216)
    private val LightSurface = Color(0xFFFAFAFA)
    val ShadowRadius = 18.dp

    /** Lo que se hunde un control al presionarlo. */
    val PressSink = 4.dp

    @Composable
    @ReadOnlyComposable
    fun isDark(): Boolean = // El tema Rosa es claro aunque el tono elegido sea intenso (un lila medio baja de 0.5 de luminancia).
        LocalPastelColors.current == null && MaterialTheme.colorScheme.background.luminance() < HALF_LUMINANCE

    /**
     * Relleno del vidrio: las barras llevan más velo para que su texto se lea sobre cualquier portada.
     * Sin desenfoque (Android 11 o menos) va casi opaco.
     */
    @Composable
    @ReadOnlyComposable
    fun surface(weight: GlassWeight = GlassWeight.Control): Color {
        val pastel = LocalPastelColors.current
        val base = when {
            isDark() -> DarkSurface
            pastel != null -> pastel.glass
            else -> LightSurface
        }
        return base.copy(alpha = if (blurSupported) weight.surfaceAlpha else FALLBACK_ALPHA)
    }

    /** El color que se ve en un vidrio teñido con [tint] (sin contar lo que haya detrás): para elegir una letra que se lea. */
    @Composable
    fun tinted(tint: Color, weight: GlassWeight = GlassWeight.Control): Color {
        if (LocalBackdrop.current == null) return tint
        val base = tint.copy(alpha = TINT_ALPHA).compositeOver(MaterialTheme.colorScheme.background)
        return surface(weight).compositeOver(base)
    }

    @Composable
    @ReadOnlyComposable
    fun shadow(): Shadow =
        Shadow(radius = ShadowRadius, color = Color.Black.copy(alpha = if (isDark()) SHADOW_ALPHA_DARK else SHADOW_ALPHA_LIGHT))

    /** Velo de la burbuja seleccionada (pestaña o chip activo). */
    @Composable
    @ReadOnlyComposable
    fun selectedFill(): Color = when {
        isDark() -> Color.White.copy(alpha = SELECTED_FILL_DARK)

        // Rosa: la burbuja activa es del acento, no gris.
        LocalPastelTheme.current -> MaterialTheme.colorScheme.primary.copy(alpha = SELECTED_FILL_PASTEL)

        else -> Color.Black.copy(alpha = SELECTED_FILL_LIGHT)
    }

    private const val SELECTED_FILL_DARK = 0.14f
    private const val SELECTED_FILL_LIGHT = 0.07f
    private const val SELECTED_FILL_PASTEL = 0.14f
}

/**
 * Convierte el elemento en vidrio líquido con la forma [shape].
 * [tint] colorea el vidrio (por ejemplo, el acento en el botón principal); [pressProgress] (0–1) lo hunde al tocarlo.
 */
@Composable
fun Modifier.liquidGlass(
    shape: CornerBasedShape = CircleShape,
    weight: GlassWeight = GlassWeight.Control,
    tint: Color = Color.Unspecified,
    fill: Color = Color.Unspecified,
    pressProgress: () -> Float = { 0f },
): Modifier {
    val backdrop = LocalBackdrop.current
    val surface = GlassDefaults.surface(weight)
    if (backdrop == null) {
        // Sin fuente (Modo Eco, Android 11 o menos, vistas previas): un velo casi opaco, sin redibujar lo de detrás.
        return graphicsLayer { sink(pressProgress()) }
            .clip(shape)
            .background(if (tint.isSpecified) tint else surface.copy(alpha = FALLBACK_SURFACE_ALPHA))
            .then(if (fill.isSpecified) Modifier.background(fill) else Modifier)
    }
    val shadow = GlassDefaults.shadow()
    return drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            vibrancy()
            blur(weight.blur.toPx())
            lens(weight.refractionHeight.toPx(), weight.refractionAmount.toPx())
        },
        highlight = { Highlight.Default },
        shadow = { shadow },
        layerBlock = { sink(pressProgress()) },
        onDrawSurface = {
            if (tint.isSpecified) {
                drawRect(tint, blendMode = BlendMode.Hue)
                drawRect(tint.copy(alpha = TINT_ALPHA))
            }
            drawRect(surface)
            if (fill.isSpecified) drawRect(fill)
        },
    )
}

/**
 * Encoge lo dibujado como si el dedo lo hundiera; con [progress] bajo 0 (el rebote al soltar) sobresale un poco. Lo ancho
 * se encoge menos en proporción: si no, los extremos de un botón largo se moverían demasiado.
 */
fun GraphicsLayerScope.sink(progress: Float) {
    val side = maxOf(size.height, size.width * WIDE_SHARE)
    if (progress == 0f || side <= 0f) return
    val scale = 1f - GlassDefaults.PressSink.toPx() / side * progress
    scaleX = scale
    scaleY = scale
}

private const val WIDE_SHARE = 0.5f

/**
 * Fondo detrás de toda la app. Oscuro: negro profundo y limpio. Si algo suena, su portada muy difuminada
 * ilumina la parte de arriba y se funde hacia el fondo (sin el velo "lodoso" de un color plano encima).
 */
@Composable
fun AmbientBackground(artworkUri: String?, modifier: Modifier = Modifier) {
    val background = MaterialTheme.colorScheme.background
    val dark = GlassDefaults.isDark()
    val context = LocalPlatformContext.current
    Box(modifier.fillMaxSize().background(background)) {
        if (artworkUri != null && GlassDefaults.blurSupported && !LocalEcoMode.current) {
            AsyncImage(
                // Se va a difuminar tanto que no se nota la resolución: una miniatura pesa una fracción en memoria.
                model = remember(artworkUri) { ImageRequest.Builder(context).data(artworkUri).size(AMBIENT_ART_PX).build() },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(AMBIENT_ART_HEIGHT)
                    .graphicsLayer {
                        scaleX = AMBIENT_ART_SCALE
                        scaleY = AMBIENT_ART_SCALE
                    }
                    .blur(AMBIENT_BLUR)
                    .alpha(if (dark) AMBIENT_ART_ALPHA_DARK else AMBIENT_ART_ALPHA_LIGHT),
            )
        }
        // Funde todo hacia el color de fondo: arriba deja ver el color, abajo queda limpio.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to background.copy(alpha = if (dark) FADE_TOP_DARK else FADE_TOP_LIGHT),
                        FADE_MIDDLE_STOP to background.copy(alpha = FADE_MIDDLE_ALPHA),
                        FADE_SOLID_STOP to background,
                    ),
                ),
        )
        // Encima del fundido: las manchas se ven en toda la pantalla, también abajo.
        LocalPastelColors.current?.let { PastelBlobs(it.blobs) }
    }
}

/** Tema Rosa: manchas suaves de rosa, lavanda y durazno detrás de todo (como papel de carta). */
@Composable
private fun PastelBlobs(colors: List<Color>) {
    Canvas(Modifier.fillMaxSize()) {
        colors.zip(BLOB_CENTERS).forEach { (color, position) ->
            val (x, y) = position
            val center = Offset(size.width * x, size.height * y)
            val radius = size.minDimension * PASTEL_BLOB_RADIUS
            drawCircle(Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), center, radius), radius, center)
        }
    }
}

/** Centro relativo (x, y) de cada mancha: arriba a la izquierda, derecha, abajo y esquina. */
private val BLOB_CENTERS = listOf(0.05f to 0.08f, 0.95f to 0.22f, 0.15f to 0.62f, 0.9f to 0.85f)
private const val PASTEL_BLOB_RADIUS = 0.75f

private const val FALLBACK_SURFACE_ALPHA = 0.92f
private const val TINT_ALPHA = 0.75f
private const val AMBIENT_ART_PX = 128
private const val AMBIENT_ART_HEIGHT = 0.75f
private const val AMBIENT_ART_SCALE = 1.4f
private const val AMBIENT_ART_ALPHA_DARK = 0.85f
private const val AMBIENT_ART_ALPHA_LIGHT = 0.55f
private val AMBIENT_BLUR = 100.dp
private const val FADE_TOP_DARK = 0.15f
private const val FADE_TOP_LIGHT = 0.25f
private const val FADE_MIDDLE_STOP = 0.45f
private const val FADE_MIDDLE_ALPHA = 0.75f
private const val FADE_SOLID_STOP = 0.7f
