// Los dibujos del recorrido: sus medidas y tiempos solo tienen sentido dentro de cada dibujo.
@file:Suppress("MagicNumber")

package dev.angel.sonora.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import dev.angel.sonora.R
import dev.angel.sonora.core.ui.component.SurcoMark
import dev.angel.sonora.core.ui.component.drawSurcoProgress
import dev.angel.sonora.feature.home.R as HomeR
import java.time.Year
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** En qué momento va la escena, de 0 a 1. Se lee al dibujar, así moverla no recompone nada. */
internal typealias SceneTime = () -> Float

/** Cuánto va de un movimiento que ocurre entre [from] y [to], con arranque y frenado suaves. */
internal fun SceneTime.between(from: Float, to: Float): Float =
    FastOutSlowInEasing.transform(((this() - from) / (to - from)).coerceIn(0f, 1f))

/** Sube entre [from] y [to] y vuelve a bajar al final, para que el bucle empiece donde acabó. */
private fun SceneTime.held(from: Float, to: Float, back: Float = 0.92f): Float = between(from, to) - between(back, 1f)

/** Inicio: un dedo toca "Sigue donde te quedaste" y la canción continúa desde donde iba. */
@Composable
internal fun HomeScene(time: SceneTime) {
    Panel(Modifier.fillMaxSize(), RoundedCornerShape(36.dp)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(
                Modifier.height(24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SurcoMark(Modifier.size(20.dp), color = INK)
                Text(stringResource(HomeR.string.app_title), style = sceneText(17, FontWeight.SemiBold))
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(104.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF9B1FC9), Color(0xFF4E0E6B))))
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Cover(0, 68.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.tour_home_card), style = sceneText(13, FontWeight.Medium), maxLines = 1)
                    Line(84.dp)
                    Line(58.dp, alpha = 0.55f, height = 6.dp)
                }
                Box(Modifier.size(50.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) {
                        val played = 0.35f + 0.4f * (((time() - 0.34f) / 0.58f).coerceIn(0f, 1f) - time.between(0.92f, 1f))
                        drawSurcoProgress(played, 3.dp.toPx(), track = INK.copy(alpha = 0.28f), color = INK)
                    }
                    PlayPause(24.dp) { time.held(0.30f, 0.36f) }
                }
            }
            SongRow(1)
            SongRow(2)
        }
    }
    Finger(
        x = { lerp(200f, 241f, time.between(0.02f, 0.22f)) },
        y = { lerp(238f, 110f, time.between(0.02f, 0.22f)) },
        press = { time.between(0.24f, 0.29f) - time.between(0.31f, 0.36f) },
        visible = { time.between(0f, 0.08f) - time.between(0.40f, 0.48f) },
    )
}

/** Reproductor: al tocar la barra la portada sube y crece; se encoge al pausar y vuelve al sonar. */
@Composable
internal fun PlayerScene(time: SceneTime) {
    val open: () -> Float = { time.held(0.16f, 0.34f, back = 0.88f) }
    val paused: () -> Float = { time.between(0.52f, 0.58f) - time.between(0.70f, 0.76f) }
    Panel(Modifier.fillMaxSize(), RoundedCornerShape(36.dp)) {
        // La lista de donde sale: se apaga al abrirse el reproductor.
        Column(
            Modifier.padding(20.dp).graphicsLayer { alpha = 0.6f * (1f - open()) },
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) { repeat(4) { SongRow(it) } }
        Panel(
            Modifier.offset(16.dp, 230.dp).size(268.dp, 54.dp).graphicsLayer { alpha = 1f - open() },
            CircleShape,
        ) {
            Column(Modifier.offset(62.dp, 17.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Line(104.dp)
                Line(64.dp, alpha = 0.55f, height = 6.dp)
            }
            Icon(Icons.Rounded.Pause, null, Modifier.offset(224.dp, 15.dp).size(24.dp), tint = INK)
        }
        Column(
            Modifier.offset(y = 194.dp).fillMaxWidth().graphicsLayer {
                alpha = open()
                translationY = (1f - open()) * 24.dp.toPx()
            },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Line(120.dp)
            Spacer(Modifier.height(12.dp))
            Canvas(Modifier.size(220.dp, 4.dp)) {
                val played = 0.3f + 0.25f * time()
                drawLine(INK.copy(alpha = 0.3f), Offset(0f, center.y), Offset(size.width, center.y), size.height, StrokeCap.Round)
                drawLine(INK, Offset(0f, center.y), Offset(size.width * played, center.y), size.height, StrokeCap.Round)
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                Icon(Icons.Rounded.SkipPrevious, null, Modifier.size(28.dp), tint = INK)
                Panel(Modifier.size(52.dp), CircleShape) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { PlayPause(28.dp) { 1f - paused() } }
                }
                Icon(Icons.Rounded.SkipNext, null, Modifier.size(28.dp), tint = INK)
            }
        }
        // Va del hueco de la barra (38 dp) a la portada grande (156 dp).
        Box(
            Modifier.graphicsLayer {
                val small = 38f / 156f
                val scale = lerp(small, 1f, open())
                transformOrigin = TransformOrigin(0f, 0f)
                translationX = lerp(24f, 72f, open()).dp.toPx()
                translationY = lerp(238f, 22f, open()).dp.toPx()
                scaleX = scale
                scaleY = scale
            },
        ) {
            Cover(
                4,
                156.dp,
                Modifier.graphicsLayer {
                    val scale = 1f - 0.16f * paused()
                    scaleX = scale
                    scaleY = scale
                },
            )
        }
    }
    Finger(
        x = { 150f },
        // Primero en el centro de la barra y luego en el de ⏸.
        y = { if (time() < 0.35f) 257f else 254f },
        press = {
            time.between(0.08f, 0.13f) - time.between(0.14f, 0.19f) +
                time.between(0.47f, 0.51f) - time.between(0.52f, 0.56f) +
                time.between(0.65f, 0.69f) - time.between(0.70f, 0.74f)
        },
        visible = {
            time.between(0.01f, 0.07f) - time.between(0.20f, 0.26f) + time.between(0.40f, 0.46f) - time.between(0.78f, 0.84f)
        },
    )
}

/** Letra: las palabras se van encendiendo con la voz y el renglón que se canta crece un poco. */
@Composable
internal fun LyricsScene(time: SceneTime) {
    val lyrics = stringResource(R.string.tour_lyrics_lines)
    val lines = remember(lyrics) { lyrics.split('\n').map { it.split(' ') } }
    val words = lines.sumOf { it.size }
    // Cada palabra ocupa el mismo rato; el final del bucle las apaga todas.
    val startOf = { word: Int -> 0.05f + 0.80f * word / words }
    Panel(Modifier.fillMaxSize(), RoundedCornerShape(36.dp)) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 22.dp), verticalArrangement = Arrangement.spacedBy(17.dp)) {
            SongRow(4) { Bars(time) { 1f } }
            var first = 0
            lines.forEach { line ->
                val from = first
                first += line.size
                Row(
                    Modifier.graphicsLayer {
                        val sung = time.between(startOf(from) - 0.03f, startOf(from)) -
                            time.between(startOf(from + line.size) - 0.03f, startOf(from + line.size))
                        val scale = 0.92f + 0.08f * sung
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin(0f, 0.5f)
                    },
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    line.forEachIndexed { index, word ->
                        val start = startOf(from + index)
                        Text(
                            word,
                            style = sceneText(24, FontWeight.Bold),
                            maxLines = 1,
                            modifier = Modifier.graphicsLayer { alpha = 0.34f + 0.66f * time.held(start, start + 0.05f, back = 0.94f) },
                        )
                    }
                }
            }
        }
    }
}

/** Tu año: las portadas se abren en abanico y van saliendo tus datos. */
@Composable
internal fun YearScene(time: SceneTime) {
    val year = remember { Year.now().toString() }
    Box(Modifier.fillMaxSize()) {
        repeat(5) { index ->
            val side = index - 2
            Cover(
                index,
                88.dp,
                Modifier.offset(106.dp, 26.dp).graphicsLayer {
                    val fan = 0.35f + 0.65f * time.held(0.04f, 0.26f)
                    translationX = side * 48.dp.toPx() * fan
                    translationY = abs(side) * 9.dp.toPx() * fan
                    rotationZ = side * 9f * fan
                },
                outlined = true,
            )
        }
        Text(
            year,
            style = sceneText(76, FontWeight.Black),
            modifier = Modifier.align(Alignment.TopCenter).offset(y = 134.dp).graphicsLayer {
                val pop = 1f + 0.10f * (time.between(0.24f, 0.32f) - time.between(0.32f, 0.42f))
                scaleX = pop
                scaleY = pop
            },
        )
        Row(
            Modifier.align(Alignment.TopCenter).offset(y = 238.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            listOf(Icons.Rounded.MusicNote, Icons.Rounded.Schedule, Icons.Rounded.Favorite).forEachIndexed { index, icon ->
                Panel(
                    Modifier.size(52.dp).graphicsLayer {
                        val shown = time.held(0.40f + 0.08f * index, 0.50f + 0.08f * index)
                        alpha = 0.35f + 0.65f * shown
                        scaleX = 0.8f + 0.2f * shown
                        scaleY = 0.8f + 0.2f * shown
                    },
                    CircleShape,
                ) { Icon(icon, null, Modifier.align(Alignment.Center).size(26.dp), tint = INK) }
            }
        }
    }
}

/** Widget: cae en su hueco de dos filas en la pantalla del teléfono y suena desde ahí. */
@Composable
internal fun WidgetScene(time: SceneTime) {
    val placed: () -> Float = { time.held(0.08f, 0.26f, back = 0.94f) }
    val playing: () -> Float = { time.held(0.52f, 0.57f, back = 0.94f) }
    val slot = RoundedCornerShape(28.dp)
    val area = Modifier.offset(18.dp, 80.dp).size(264.dp, 144.dp)
    Panel(Modifier.fillMaxSize(), RoundedCornerShape(36.dp)) {
        listOf(22.dp, 238.dp).forEach { y ->
            Row(Modifier.offset(24.dp, y), horizontalArrangement = Arrangement.spacedBy(25.dp)) {
                repeat(4) { Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(INK.copy(alpha = 0.20f))) }
            }
        }
        Box(area.border(1.5.dp, INK.copy(alpha = 0.35f), slot))
        Column(
            area
                .graphicsLayer {
                    alpha = placed()
                    translationY = (1f - placed()) * -46.dp.toPx()
                    val scale = 1.12f - 0.12f * placed()
                    scaleX = scale
                    scaleY = scale
                }
                .shadow(10.dp, slot)
                .clip(slot)
                .background(Color(0xFF17171F))
                .padding(12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Cover(2, 64.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Line(126.dp)
                    Line(78.dp, alpha = 0.55f, height = 6.dp)
                }
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                Icon(Icons.Rounded.SkipPrevious, null, Modifier.size(30.dp), tint = INK)
                Box(Modifier.size(46.dp).clip(CircleShape).background(Color(0xFFFF4F7B)), contentAlignment = Alignment.Center) {
                    PlayPause(28.dp, playing)
                }
                Icon(Icons.Rounded.SkipNext, null, Modifier.size(30.dp), tint = INK)
            }
        }
    }
    Finger(
        x = { lerp(230f, 150f, time.between(0.32f, 0.44f)) },
        y = { lerp(262f, 189f, time.between(0.32f, 0.44f)) },
        press = { time.between(0.46f, 0.51f) - time.between(0.53f, 0.58f) },
        visible = { time.between(0.32f, 0.38f) - time.between(0.60f, 0.68f) },
    )
}

/** Superficie clara translúcida sobre el degradado, como las tarjetas de "Tu año en Surco". */
@Composable
private fun Panel(modifier: Modifier, shape: Shape, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier.clip(shape).background(INK.copy(alpha = 0.16f)).border(1.dp, INK.copy(alpha = 0.26f), shape),
        content = content,
    )
}

/** Un renglón de texto figurado. */
@Composable
internal fun Line(width: Dp, alpha: Float = 0.92f, height: Dp = 8.dp) {
    Box(Modifier.size(width, height).clip(CircleShape).background(INK.copy(alpha = alpha)))
}

@Composable
private fun SongRow(cover: Int, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().height(40.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Cover(cover, 40.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Line(SONG_WIDTHS[cover % SONG_WIDTHS.size])
            Line(56.dp, alpha = 0.5f, height = 6.dp)
        }
        trailing()
    }
}

/** Portadas inventadas: un degradado y un motivo sencillo cada una. */
@Composable
internal fun Cover(index: Int, size: Dp, modifier: Modifier = Modifier, outlined: Boolean = false) {
    val shape = RoundedCornerShape(size * 0.2f)
    Box(
        modifier
            .size(size)
            .clip(shape)
            .background(Brush.linearGradient(COVERS[index % COVERS.size]))
            .then(if (outlined) Modifier.border(2.dp, INK, shape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (index == 0) SurcoMark(Modifier.size(size * 0.56f), color = INK) else Canvas(Modifier.fillMaxSize()) { drawMotif(index) }
    }
}

private fun DrawScope.drawMotif(index: Int) {
    val unit = size.minDimension
    when (index) {
        // Un sol sobre el mar.
        1 -> {
            drawCircle(INK, unit * 0.22f, Offset(center.x, unit * 0.46f))
            repeat(3) { line ->
                val half = unit * (0.30f - 0.06f * line)
                val y = unit * (0.70f + 0.09f * line)
                drawLine(INK.copy(alpha = 0.8f), Offset(center.x - half, y), Offset(center.x + half, y), unit * 0.035f, StrokeCap.Round)
            }
        }

        // Un ecualizador.
        2 -> listOf(0.24f, 0.46f, 0.62f, 0.38f, 0.20f).forEachIndexed { bar, height ->
            val x = unit * (0.24f + 0.13f * bar)
            val half = unit * height / 2
            drawLine(INK, Offset(x, center.y - half), Offset(x, center.y + half), unit * 0.07f, StrokeCap.Round)
        }

        // Una luna.
        3 -> {
            drawCircle(INK, unit * 0.24f, center)
            drawCircle(COVERS[3].first(), unit * 0.20f, Offset(center.x + unit * 0.11f, center.y - unit * 0.07f))
        }

        // Ondas desde una esquina.
        else -> repeat(4) { ring ->
            drawCircle(
                INK.copy(alpha = 0.9f - 0.18f * ring),
                unit * (0.18f + 0.18f * ring),
                Offset(unit * 0.22f, unit * 0.80f),
                style = Stroke(unit * 0.045f),
            )
        }
    }
}

/** Las barritas de "está sonando". */
@Composable
private fun Bars(time: SceneTime, visible: () -> Float) {
    Canvas(Modifier.size(22.dp).graphicsLayer { alpha = visible().coerceIn(0f, 1f) }) {
        repeat(3) { bar ->
            val wave = 0.5f + 0.5f * sin(time() * 2 * PI.toFloat() * (9 + 2 * bar) + bar)
            val height = size.height * (0.25f + 0.6f * wave)
            val x = size.width * (0.2f + 0.3f * bar)
            drawLine(INK, Offset(x, size.height * 0.95f), Offset(x, size.height * 0.95f - height), 3.5.dp.toPx(), StrokeCap.Round)
        }
    }
}

/** ▶ que se vuelve ⏸ según [playing] (0 a 1). */
@Composable
private fun PlayPause(size: Dp, playing: () -> Float) = Swap(Icons.Rounded.PlayArrow, Icons.Rounded.Pause, size, Modifier, playing)

@Composable
private fun Swap(from: ImageVector, to: ImageVector, size: Dp, modifier: Modifier, progress: () -> Float) {
    Box(modifier.size(size)) {
        Icon(from, null, Modifier.fillMaxSize().graphicsLayer { alpha = 1f - progress().coerceIn(0f, 1f) }, tint = INK)
        Icon(to, null, Modifier.fillMaxSize().graphicsLayer { alpha = progress().coerceIn(0f, 1f) }, tint = INK)
    }
}

/** El dedo que toca: un círculo claro que se hunde al presionar. [x] y [y], su centro en dp del dibujo. */
@Composable
private fun Finger(x: () -> Float, y: () -> Float, press: () -> Float, visible: () -> Float) {
    Box(
        Modifier
            .size(38.dp)
            .graphicsLayer {
                translationX = (x() - 19f).dp.toPx()
                translationY = (y() - 19f).dp.toPx()
                alpha = visible().coerceIn(0f, 1f)
                val scale = 1f - 0.28f * press()
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(INK.copy(alpha = 0.45f))
            .border(2.dp, INK.copy(alpha = 0.9f), CircleShape),
    )
}

internal fun sceneText(size: Int, weight: FontWeight) = TextStyle(color = INK, fontSize = size.sp, fontWeight = weight)

private val SONG_WIDTHS = listOf(118.dp, 96.dp, 130.dp, 84.dp)

internal val COVERS = listOf(
    listOf(Color(0xFFFF5A1F), Color(0xFFB0306A)),
    listOf(Color(0xFFFFB84C), Color(0xFFFF4F7B)),
    listOf(Color(0xFF2EC4B6), Color(0xFF1E5AA8)),
    listOf(Color(0xFF5B4BD6), Color(0xFF241A5C)),
    listOf(Color(0xFFFF6FA3), Color(0xFF6A3BE0)),
)
