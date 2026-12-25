package dev.angel.sonora.feature.home.recap

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.Recap
import dev.angel.sonora.core.domain.model.RecapPeriod
import dev.angel.sonora.core.ui.R as UiR
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.format.artistOrUnknown
import dev.angel.sonora.core.ui.glass.LightBarIcons
import dev.angel.sonora.core.ui.glass.LiquidButton
import dev.angel.sonora.core.ui.glass.LocalBackdrop
import dev.angel.sonora.core.ui.performance.LocalEcoMode
import dev.angel.sonora.feature.home.R
import java.text.NumberFormat
import kotlinx.coroutines.delay

/**
 * "Tu año en Surco": el resumen del año en páginas a pantalla completa, como una historia. Tocar a la derecha sigue y
 * a la izquierda vuelve; cada página sigue sola a los [PAGE_MS]. Termina en la tarjeta para compartir. En Modo Eco,
 * sin animaciones.
 */
@Composable
fun YearStoryRoute(onBack: () -> Unit, viewModel: YearStoryViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val recap = state.recap
    LightBarIcons()
    Box(Modifier.fillMaxSize().background(StoryPage.FINAL.bottom)) {
        when {
            state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = INK)

            recap == null || recap.isEmpty -> Column(
                Modifier.align(Alignment.Center).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                Text(stringResource(R.string.year_story_empty, state.year), style = body(), textAlign = TextAlign.Center)
                StoryButton(stringResource(UiR.string.action_close), onClick = onBack)
            }

            else -> Story(recap, onBack)
        }
    }
}

@Composable
private fun Story(recap: Recap, onClose: () -> Unit) {
    val pages = remember(recap) { StoryPage.of(recap) }
    var index by rememberSaveable { mutableIntStateOf(0) }
    val page = pages[index.coerceIn(pages.indices)]
    val eco = LocalEcoMode.current
    val top by animateColorAsState(page.top, if (eco) tween(0) else tween(COLOR_MS), label = "arriba")
    val bottom by animateColorAsState(page.bottom, if (eco) tween(0) else tween(COLOR_MS), label = "abajo")
    val last = page == StoryPage.FINAL
    val progress = remember { Animatable(0f) }
    LaunchedEffect(index) {
        progress.snapTo(0f)
        if (last) return@LaunchedEffect
        if (eco) delay(PAGE_MS.toLong()) else progress.animateTo(1f, tween(PAGE_MS, easing = LinearEasing))
        // Un toque justo al cambiar sola pasaba del final, y luego había que volver dos veces.
        index = (index + 1).coerceAtMost(pages.lastIndex)
    }
    if (index > 0) BackHandler { index-- }
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(top, bottom)))
            .pointerInput(pages, last) {
                detectTapGestures { offset ->
                    when {
                        offset.x < size.width / THIRDS -> if (index > 0) index--
                        !last -> index = (index + 1).coerceAtMost(pages.lastIndex)
                    }
                }
            },
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Segments(pages.size, index, progress.value, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End) {
                CloseButton(onClose)
            }
            AnimatedContent(
                targetState = page,
                transitionSpec = {
                    if (eco) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        (fadeIn(tween(PAGE_FADE_MS)) + slideInHorizontally { it / SLIDE_FRACTION }) togetherWith
                            (fadeOut(tween(PAGE_FADE_MS)) + slideOutHorizontally { -it / SLIDE_FRACTION })
                    }
                },
                label = "pagina",
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) { shown ->
                PageContent(shown, recap)
            }
        }
    }
}

/** Sobre los colores de la historia, no sobre los del tema: con el vidrio claro de Rosa la ✕ blanca no se veía. */
@Composable
private fun CloseButton(onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        colors = IconButtonDefaults.iconButtonColors(containerColor = INK.copy(alpha = GLASS_FILL_ALPHA), contentColor = INK),
    ) {
        Icon(Icons.Rounded.Close, stringResource(UiR.string.action_close))
    }
}

/** Una rayita por página: las vistas llenas, la actual se va llenando. */
@Composable
private fun Segments(count: Int, current: Int, progress: Float, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(count) { i ->
            val fill = when {
                i < current -> 1f
                i == current -> progress
                else -> 0f
            }
            Box(Modifier.weight(1f).height(3.dp).clip(RoundedCornerShape(2.dp)).background(INK.copy(alpha = TRACK_ALPHA))) {
                Box(Modifier.fillMaxWidth(fill).height(3.dp).background(INK))
            }
        }
    }
}

@Composable
private fun PageContent(page: StoryPage, recap: Recap) {
    val scroll = page == StoryPage.SONGS
    Column(
        Modifier
            .fillMaxSize()
            .then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)
            .padding(horizontal = 28.dp, vertical = 16.dp),
        verticalArrangement = if (scroll) Arrangement.spacedBy(16.dp) else Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        when (page) {
            StoryPage.INTRO -> Intro(recap)
            StoryPage.MINUTES -> Minutes(recap)
            StoryPage.ARTIST -> TopArtist(recap)
            StoryPage.SONGS -> TopSongs(recap)
            StoryPage.MOMENTS -> Moments(recap)
            StoryPage.DISCOVERY -> Discovery(recap)
            StoryPage.FINAL -> Final(recap)
        }
    }
}

@Composable
private fun ColumnScope.Intro(recap: Recap) {
    val artworks = recap.topTracks.mapNotNull { it.track.artworkUri }.take(COLLAGE)
    if (artworks.isNotEmpty()) {
        Row(Modifier.align(Alignment.CenterHorizontally), horizontalArrangement = Arrangement.spacedBy(COLLAGE_OVERLAP)) {
            artworks.forEachIndexed { i, uri ->
                val tilt = (i - (artworks.size - 1) / 2f) * TILT_DEGREES
                Artwork(
                    uri,
                    contentDescription = null,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.size(84.dp).graphicsLayer { rotationZ = tilt }.border(2.dp, INK, RoundedCornerShape(16.dp)),
                )
            }
        }
        Spacer(Modifier.height(16.dp))
    }
    Label(stringResource(R.string.year_story_intro_label))
    Text(recap.period.year.toString(), style = TextStyle(color = INK, fontSize = 96.sp, fontWeight = FontWeight.Black))
    Text(stringResource(R.string.year_story_intro_subtitle), style = title())
    Spacer(Modifier.height(24.dp))
    Text(stringResource(R.string.year_story_hint), style = body().copy(color = INK_MUTED, fontSize = 14.sp))
}

@Composable
private fun Minutes(recap: Recap) {
    val number = NumberFormat.getIntegerInstance(LocalLocale.current.platformLocale)
    val eco = LocalEcoMode.current
    var target by remember { mutableIntStateOf(if (eco) recap.minutes.toInt() else 0) }
    LaunchedEffect(recap.minutes) { target = recap.minutes.toInt() }
    val shown by animateIntAsState(target, if (eco) tween(0) else tween(COUNT_MS), label = "minutos")
    Label(stringResource(R.string.year_story_minutes_label))
    Text(number.format(shown), style = TextStyle(color = INK, fontSize = 72.sp, fontWeight = FontWeight.Black), maxLines = 1)
    Text(pluralStringResource(R.plurals.recap_minutes, recap.minutes.toInt().coerceAtLeast(0)), style = title())
    val hours = if (recap.minutes >= MINUTES_PER_HOUR) roundedHours(recap.minutes) else 0
    val days = hours / HOURS_PER_DAY
    when {
        days >= 1 -> Text(pluralStringResource(R.plurals.year_story_days, days, days), style = body())
        hours >= 1 -> Text(pluralStringResource(R.plurals.year_story_hours, hours, hours), style = body())
    }
}

@Composable
private fun ColumnScope.TopArtist(recap: Recap) {
    val artist = recap.topArtists.first()
    Label(stringResource(R.string.year_story_artist_label))
    Breathing(Modifier.align(Alignment.CenterHorizontally)) {
        // Antes, si ninguna de sus canciones estaba entre las cinco más escuchadas, salía la portada de otro artista.
        Artwork(
            recap.topArtistTrack?.artworkUri,
            contentDescription = null,
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier.size(220.dp),
        )
    }
    Text(
        artist.name,
        style = TextStyle(color = INK, fontSize = 40.sp, fontWeight = FontWeight.Black),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
    Text(pluralStringResource(R.plurals.year_story_plays, artist.plays, artist.plays), style = body())
}

@Composable
private fun TopSongs(recap: Recap) {
    val eco = LocalEcoMode.current
    var visible by remember { mutableIntStateOf(if (eco) recap.topTracks.size else 0) }
    LaunchedEffect(Unit) {
        while (visible < recap.topTracks.size) {
            delay(STAGGER_MS)
            visible++
        }
    }
    Spacer(Modifier.height(24.dp))
    Label(stringResource(R.string.year_story_songs_label))
    recap.topTracks.forEachIndexed { i, item ->
        AnimatedVisibility(
            visible = i < visible,
            enter = if (eco) EnterTransition.None else fadeIn(tween(PAGE_FADE_MS)) + slideInVertically { it / 2 },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    "${i + 1}",
                    style = TextStyle(color = INK, fontSize = 28.sp, fontWeight = FontWeight.Black),
                    modifier = Modifier.width(32.dp),
                )
                Artwork(
                    item.track.artworkUri,
                    contentDescription = null,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.size(60.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(item.track.title, style = title().copy(fontSize = 18.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(artistOrUnknown(item.track.artist), style = body().copy(color = INK_MUTED, fontSize = 15.sp), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun Moments(recap: Recap) {
    val locale = LocalLocale.current.platformLocale
    Label(stringResource(R.string.year_story_moments_label))
    recap.favoriteHour?.let { Fact(stringResource(R.string.year_story_favorite_hour), hourLabel(it, locale)) }
    recap.favoriteMonth?.let { month ->
        Fact(
            stringResource(R.string.year_story_favorite_month),
            periodLabel(RecapPeriod(recap.period.year, month), locale).substringBefore(' '),
        )
    }
    if (recap.longestStreakDays > 1) {
        Fact(
            stringResource(R.string.year_story_streak),
            pluralStringResource(R.plurals.year_story_streak_value, recap.longestStreakDays, recap.longestStreakDays),
        )
    }
    recap.topGenres.firstOrNull()?.let { Fact(stringResource(R.string.recap_top_genre), it.name) }
}

@Composable
private fun ColumnScope.Discovery(recap: Recap) {
    val found = recap.discovery ?: return
    Label(stringResource(R.string.year_story_discovery_label))
    Breathing(Modifier.align(Alignment.CenterHorizontally)) {
        Artwork(found.track.artworkUri, contentDescription = null, shape = RoundedCornerShape(28.dp), modifier = Modifier.size(200.dp))
    }
    Text(
        found.track.title,
        style = TextStyle(color = INK, fontSize = 32.sp, fontWeight = FontWeight.Black),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
    Text(artistOrUnknown(found.track.artist), style = title())
    if (recap.newTracks > 1) {
        Text(pluralStringResource(R.plurals.year_story_new_songs, recap.newTracks - 1, recap.newTracks - 1), style = body())
    }
}

/** La tarjeta de siempre (si no cabe, se desliza) y, siempre a la vista, compartirla y escuchar el top del año. */
@Composable
private fun ColumnScope.Final(recap: Recap) {
    val actions = LocalTrackActions.current
    val title = stringResource(R.string.year_story_title, recap.period.year)
    Label(stringResource(R.string.year_story_final_label))
    ShareableRecap(recap, Modifier.weight(1f, fill = false), buttonInView = true)
    if (recap.topTracks.isNotEmpty()) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            StoryButton(stringResource(R.string.year_story_play_top), icon = true) {
                actions.play(recap.topTracks.map { it.track }, from = title)
            }
        }
    }
}

/** La portada late despacio, como en el reproductor. */
@Composable
private fun Breathing(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val eco = LocalEcoMode.current
    val scale = if (eco) {
        1f
    } else {
        val transition = rememberInfiniteTransition(label = "respira")
        transition.animateFloat(1f, BREATH_SCALE, infiniteRepeatable(tween(BREATH_MS), RepeatMode.Reverse), label = "escala").value
    }
    Box(
        modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        },
    ) { content() }
}

/** Un velo fijo, como el de [Fact]: con el tema claro, el vidrio de la app quedaba blanco y su letra blanca no se leía (24/12). */
@Composable
private fun StoryButton(text: String, icon: Boolean = false, onClick: () -> Unit) {
    CompositionLocalProvider(LocalBackdrop provides null) {
        LiquidButton(onClick = onClick, tint = INK.copy(alpha = BUTTON_TINT_ALPHA)) {
            if (icon) Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
            Text(text)
        }
    }
}

/** Dato en un vidrio claro sobre el degradado (el GlassCard de la app depende del tema y aquí el fondo es fijo). */
@Composable
private fun Fact(label: String, value: String) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(INK.copy(alpha = GLASS_FILL_ALPHA))
            .border(1.dp, INK.copy(alpha = GLASS_BORDER_ALPHA), shape)
            .padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        Text(
            label.uppercase(),
            style = TextStyle(color = INK_MUTED, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp),
        )
        Text(value, style = title(), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Label(text: String) {
    Text(text.uppercase(), style = TextStyle(color = INK_MUTED, fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp))
}

private fun title() = TextStyle(color = INK, fontSize = 24.sp, fontWeight = FontWeight.Bold)

private fun body() = TextStyle(color = INK, fontSize = 18.sp)

private val INK = Color(0xFFF5F5F7)
private val INK_MUTED = Color(0xCCF5F5F7)

/** Cada página dura 7 s si no se toca; los colores del fondo pasan en 0.6 s. */
private const val PAGE_MS = 7_000
private const val COLOR_MS = 600
private const val PAGE_FADE_MS = 350
private const val SLIDE_FRACTION = 6
private const val COUNT_MS = 1_600
private const val STAGGER_MS = 180L
private const val THIRDS = 3
private const val COLLAGE = 4

/** Las portadas de la portada de la historia se enciman un poco. */
private val COLLAGE_OVERLAP = (-18).dp
private const val TILT_DEGREES = 6f
private const val BREATH_SCALE = 1.04f
private const val BREATH_MS = 2_400
private const val TRACK_ALPHA = 0.3f
private const val GLASS_FILL_ALPHA = 0.12f
private const val GLASS_BORDER_ALPHA = 0.25f
private const val BUTTON_TINT_ALPHA = 0.22f
private const val HOURS_PER_DAY = 24
