// Los dibujos del mosaico: sus medidas solo tienen sentido dentro de cada dibujo.
@file:Suppress("MagicNumber")

package dev.angel.sonora.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import dev.angel.sonora.R
import dev.angel.sonora.core.ui.component.drawSurcoProgress
import dev.angel.sonora.update.Change
import dev.angel.sonora.update.VersionChanges

/**
 * El dibujo de cada cambio en el mosaico ([ChangesMosaic]). Las notas son solo texto y las lee una versión anterior a ellas,
 * así que se elige por sus palabras: primero las del título y luego las de todo el cambio. Los que tienen [icon] usan el
 * dibujo común; los demás, uno propio.
 */
internal enum class ChangePicture(private val words: String, val icon: ImageVector? = null) {
    RESUME("donde (te quedaste|ibas)|inicio renovado"),
    WIDGET("widget"),
    YEAR("tu ano|resumen"),
    TOUR("recorrido|paseo"),
    LYRICS("letras?"),
    AGAIN("reintentar|de nuevo", Icons.Rounded.Refresh),
    BATTERY("no se corte|corta la musica|segundo plano|bateria", Icons.Rounded.BatteryChargingFull),
    BETTER("mejorar (la )?calidad|version mejor", Icons.Rounded.HighQuality),
    HEADPHONES("audifonos|auriculares", Icons.Rounded.Headphones),
    DOWNLOAD("descargas?|descargar|descargado|sin conexion|bajar", Icons.Rounded.Download),
    VIDEO("videos?", Icons.Rounded.SmartDisplay),
    AI("ia|recomendaciones|recomendador", Icons.Rounded.AutoAwesome),
    SEARCH("buscar|busca|busqueda|buscador", Icons.Rounded.Search),
    TIMER("temporizador", Icons.Rounded.Timer),
    SHARE("compartir|comparte", Icons.Rounded.Share),
    CAST("xbox|tv|television|chromecast", Icons.Rounded.Cast),
    SOUND("ecualizador|sonido|audio|calidad|volumen", Icons.Rounded.GraphicEq),
    LIST("listas?|cola", Icons.AutoMirrored.Rounded.QueueMusic),
    COVER("portadas?|caratulas?|album|albumes", Icons.Rounded.Album),
    SAFE("seguridad|proteccion|privacidad|recuperar", Icons.Rounded.Shield),
    LOOK("tema|temas|color|colores|diseno", Icons.Rounded.Palette),
    SONG("", Icons.Rounded.MusicNote),
    ;

    private val pattern = Regex("""\b($words)\b""")

    private fun fits(text: String) = words.isNotEmpty() && pattern.containsMatchIn(text)

    companion object {
        fun of(change: Change): ChangePicture = listOfNotNull(change.title, change.text)
            .map(VersionChanges::plain)
            .firstNotNullOfOrNull { text -> entries.firstOrNull { it.fits(text) } }
            ?: SONG
    }
}

/** El dibujo entero, escalado: mide [PICTURE] por [scale]. Es decorativo: TalkBack lee el texto. */
@Composable
internal fun Picture(picture: ChangePicture, color: Int, time: SceneTime, scale: Float, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density * scale, fontScale = 1f)) {
        Box(modifier.size(PICTURE).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
            when (picture) {
                ChangePicture.RESUME -> ResumeBar(time, Modifier.fillMaxWidth(), small = true)
                ChangePicture.WIDGET -> MiniWidget()
                ChangePicture.YEAR -> CoverFan(time)
                ChangePicture.TOUR -> MiniTour(time)
                ChangePicture.LYRICS -> MiniLyrics(time)
                else -> picture.icon?.let { IconOnGrooves(it, color) }
            }
        }
    }
}

/** "Sigue donde te quedaste": la tarjeta de Inicio, con su aro avanzando. */
@Composable
internal fun ResumeBar(time: SceneTime, modifier: Modifier, small: Boolean = false) {
    val cover = if (small) 40.dp else 56.dp
    Row(
        modifier
            .clearAndSetSemantics {}
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0x80120628))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (small) 10.dp else 14.dp),
    ) {
        Cover(4, cover)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Line(if (small) 38.dp else 120.dp)
            Line(if (small) 26.dp else 78.dp, alpha = 0.55f, height = 6.dp)
        }
        Box(Modifier.size(if (small) 32.dp else 46.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                drawSurcoProgress(0.62f * time.between(0.1f, 1f), 3.dp.toPx(), track = INK.copy(alpha = 0.28f), color = INK)
            }
            Icon(Icons.Rounded.PlayArrow, null, Modifier.size(if (small) 18.dp else 24.dp), tint = INK)
        }
    }
}

@Composable
private fun MiniLyrics(time: SceneTime) {
    val lyrics = stringResource(R.string.tour_lyrics_lines)
    val lines = remember(lyrics) { lyrics.split('\n').take(3).map { it.split(' ') } }
    // Al final queda a media canción: el último renglón, por cantar.
    val sung = lines.dropLast(1).sumOf { it.size }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        var first = 0
        lines.forEach { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                line.forEach { word ->
                    val start = 0.05f + 0.85f * first++ / sung
                    Text(
                        word,
                        style = sceneText(17, FontWeight.Bold),
                        maxLines = 1,
                        modifier = Modifier.graphicsLayer {
                            alpha =
                                if (start < 0.9f) 0.45f + 0.55f * time.between(start, start + 0.1f) else 0.45f
                        },
                    )
                }
            }
        }
    }
}

/** Tres portadas que se abren en abanico. */
@Composable
private fun CoverFan(time: SceneTime) {
    listOf(1 to -1, 3 to 1, 2 to 0).forEach { (cover, side) ->
        Cover(
            cover,
            66.dp,
            Modifier.graphicsLayer {
                val fan = time.between(0.05f, 0.6f)
                translationX = side * 41.dp.toPx() * fan
                translationY = if (side == 0) 0f else 7.dp.toPx() * fan
                rotationZ = side * 14f * fan
            },
        )
    }
}

@Composable
private fun MiniWidget() {
    Row(
        Modifier
            .size(148.dp, 76.dp)
            .shadow(8.dp, RoundedCornerShape(20.dp))
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xFF14101F))
            .padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Cover(2, 50.dp)
        Icon(Icons.Rounded.SkipPrevious, null, Modifier.size(17.dp), tint = INK)
        Box(Modifier.size(30.dp).clip(CircleShape).background(Color(0xFFFF4F7B)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Pause, null, Modifier.size(18.dp), tint = INK)
        }
        Icon(Icons.Rounded.SkipNext, null, Modifier.size(17.dp), tint = INK)
    }
}

/** El paseo: una fila señalada con su aro y el cuadro que la explica. */
@Composable
private fun MiniTour(time: SceneTime) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TourRow(alpha = 0.35f) { Line(70.dp, alpha = 0.35f) }
        TourRow(Modifier.border(2.dp, INK, RoundedCornerShape(12.dp))) { Line(86.dp) }
        Row(
            Modifier
                .offset(x = 18.dp)
                .size(126.dp, 38.dp)
                .graphicsLayer {
                    val shown = time.between(0.3f, 0.7f)
                    alpha = shown
                    translationY = (1f - shown) * 10.dp.toPx()
                }
                .clip(RoundedCornerShape(12.dp))
                .background(INK)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.size(50.dp, 6.dp).clip(CircleShape).background(Color(0xFF2A1C4A)))
                Box(Modifier.size(34.dp, 5.dp).clip(CircleShape).background(Color(0x802A1C4A)))
            }
            Box(Modifier.size(34.dp, 18.dp).clip(CircleShape).background(Color(0xFFFF4F7B)))
        }
    }
}

@Composable
private fun TourRow(modifier: Modifier = Modifier, alpha: Float = 0.92f, line: @Composable RowScope.() -> Unit) {
    Row(
        modifier.fillMaxWidth().height(28.dp).padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Box(Modifier.size(12.dp).clip(CircleShape).background(INK.copy(alpha = alpha)))
        line()
    }
}

/** Lo que no tiene dibujo propio: su icono como portada, sobre los surcos de un disco. */
@Composable
private fun IconOnGrooves(icon: ImageVector, color: Int) {
    Canvas(Modifier.fillMaxSize()) {
        listOf(43.dp to 0.30f, 54.dp to 0.16f).forEach { (radius, alpha) ->
            drawCircle(INK.copy(alpha = alpha), radius.toPx(), style = Stroke(1.5.dp.toPx()))
        }
    }
    Box(
        Modifier
            .size(62.dp)
            .shadow(6.dp, RoundedCornerShape(18.dp))
            .clip(RoundedCornerShape(18.dp))
            .background(Brush.linearGradient(COVERS[color % COVERS.size])),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, Modifier.size(34.dp), tint = INK) }
}

internal val PICTURE = DpSize(148.dp, 112.dp)
