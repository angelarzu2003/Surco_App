package dev.angel.sonora.feature.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Abc
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.domain.model.LyricLine
import dev.angel.sonora.core.domain.model.Lyrics
import dev.angel.sonora.core.domain.model.LyricsSource
import dev.angel.sonora.core.domain.model.TranslationResult
import dev.angel.sonora.core.ui.component.SkeletonLines
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.performance.LocalEcoMode
import dev.angel.sonora.feature.player.R

/**
 * Letra a pantalla completa (extra "Letras y karaoke" del plan): la línea actual resaltada y centrada,
 * desplazamiento automático, tocar una línea salta a ese momento; palabra por palabra si el LRC lo trae.
 */
@Composable
internal fun LyricsView(
    state: LyricsUiState,
    /** Dónde va la canción (ver [rememberSongPosition]); se lee lo más adentro posible para no recomponer todo. */
    position: LongState,
    onSeek: (Long) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    translation: TranslationUi = TranslationUi.Off,
    onTranslate: () -> Unit = {},
    romanization: TranslationUi = TranslationUi.Off,
    /** null: no hay nada que romanizar y el botón no sale. */
    onRomanize: (() -> Unit)? = null,
    onShare: (Lyrics) -> Unit = {},
    /** "Buscar de nuevo" cuando no se encontró la letra. */
    onRetry: () -> Unit = {},
    /** Lo que se adelantó o atrasó esta letra. */
    sync: LyricsSync = LyricsSync(),
) {
    val shifted = rememberShifted(position, sync.offsetMs)
    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.player_lyrics), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (state is LyricsUiState.Ready && !state.lyrics.instrumental) {
                val on = translation != TranslationUi.Off
                val romanized = romanization != TranslationUi.Off
                LiquidIconButton(Icons.Rounded.Share, stringResource(R.string.lyrics_card_title), onClick = { onShare(state.lyrics) })
                if (onRomanize != null) {
                    LiquidIconButton(
                        Icons.Rounded.Abc,
                        stringResource(if (romanized) R.string.lyrics_romanize_off else R.string.lyrics_romanize),
                        onClick = onRomanize,
                        tint = if (romanized) MaterialTheme.colorScheme.primary else null,
                    )
                }
                LiquidIconButton(
                    Icons.Rounded.Translate,
                    stringResource(if (on) R.string.lyrics_translate_off else R.string.lyrics_translate),
                    onClick = onTranslate,
                    tint = if (on) MaterialTheme.colorScheme.primary else null,
                )
            }
            LiquidIconButton(Icons.Rounded.Close, stringResource(R.string.lyrics_close), onClick = onClose)
        }
        if (state is LyricsUiState.Ready) {
            if (onRomanize != null) RomanizationStatus(romanization)
            TranslationStatus(translation)
        }
        val lines = LineExtras.of(
            (romanization as? TranslationUi.Ready)?.lines.takeIf { onRomanize != null },
            (translation as? TranslationUi.Ready)?.lines,
        )
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when (state) {
                LyricsUiState.Hidden, LyricsUiState.Loading -> SkeletonLines(Modifier.padding(horizontal = 24.dp))

                LyricsUiState.NotFound -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Note(stringResource(R.string.lyrics_none))
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.lyrics_retry)) }
                }

                // La línea que se toca suena ahí mismo: se le quita el ajuste.
                is LyricsUiState.Ready -> LyricsContent(state.lyrics, shifted, { onSeek((it - sync.offsetMs).coerceAtLeast(0)) }, lines)
            }
        }
        if (state is LyricsUiState.Ready) {
            LyricsFooter(stringResource(creditOf(state.lyrics.source)), sync.takeIf { state.lyrics.isSynced })
        }
    }
}

private fun creditOf(source: LyricsSource): Int = when (source) {
    LyricsSource.EMBEDDED -> R.string.lyrics_source_file
    LyricsSource.LRCLIB -> R.string.lyrics_source
    LyricsSource.LYRICS_PLUS -> R.string.lyrics_source_plus
}

/** Lo que va debajo de cada línea: cómo suena y qué significa. */
internal class LineExtras(private val romanized: List<String?>?, private val translated: List<String?>?) {
    fun at(index: Int): List<String> = listOfNotNull(romanized?.getOrNull(index), translated?.getOrNull(index))

    companion object {
        fun of(romanized: List<String?>?, translated: List<String?>?): LineExtras? =
            if (romanized == null && translated == null) null else LineExtras(romanized, translated)
    }
}

/** Qué pasa con la romanización; nada si salió bien (se ve en la letra) o está apagada. */
@Composable
private fun RomanizationStatus(romanization: TranslationUi) {
    val text = when (romanization) {
        TranslationUi.Working -> R.string.lyrics_romanizing

        is TranslationUi.Failed -> if (romanization.reason == TranslationResult.Reason.OFFLINE) {
            R.string.lyrics_romanize_offline
        } else {
            R.string.lyrics_romanize_failed
        }

        else -> return
    }
    Note(stringResource(text))
}

/** Qué pasa con la traducción (traduciendo, lista, sin red); nada mientras está apagada. */
@Composable
private fun TranslationStatus(translation: TranslationUi) {
    val text = when (translation) {
        TranslationUi.Off -> return

        TranslationUi.Working -> R.string.lyrics_translating

        is TranslationUi.Ready -> R.string.lyrics_translated

        TranslationUi.SameLanguage -> R.string.lyrics_translate_same

        is TranslationUi.Failed -> when (translation.reason) {
            TranslationResult.Reason.OFFLINE -> R.string.lyrics_translate_offline
            TranslationResult.Reason.ERROR -> R.string.lyrics_translate_failed
        }
    }
    Note(stringResource(text))
}

@Composable
private fun LyricsContent(lyrics: Lyrics, position: LongState, onSeek: (Long) -> Unit, translations: LineExtras?) {
    when {
        lyrics.instrumental && !lyrics.isSynced -> Note(stringResource(R.string.lyrics_instrumental))

        lyrics.isSynced -> SyncedLyrics(lyrics, position, onSeek, translations)

        translations != null -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 16.dp)) {
            lyrics.plain.orEmpty().lines().forEachIndexed { index, line ->
                Text(line, style = MaterialTheme.typography.titleMedium)
                translations.at(index).forEach { Translated(it) }
            }
        }

        else -> Text(
            text = lyrics.plain.orEmpty(),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
        )
    }
}

/** La línea traducida, debajo de la original, más chica y tenue. */
@Composable
private fun Translated(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TRANSLATION_ALPHA),
        modifier = Modifier.padding(bottom = 4.dp),
    )
}

@Composable
private fun SyncedLyrics(lyrics: Lyrics, position: LongState, onSeek: (Long) -> Unit, translations: LineExtras?) {
    val current by remember(lyrics, position) { derivedStateOf { lyrics.lineAt(position.longValue) } }
    val listState = rememberLazyListState()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Con el relleno superior de media pantalla, la línea quedaría al centro; se sube a un tercio de la altura.
        val scrollOffset = with(LocalDensity.current) { (maxHeight / 2 - maxHeight / CENTER_FRACTION).roundToPx() }
        LaunchedEffect(current) {
            if (current >= 0) listState.animateScrollToItem(current, scrollOffset)
        }
        LazyColumn(
            modifier = Modifier.fadingEdges(),
            state = listState,
            contentPadding = PaddingValues(vertical = maxHeight / 2),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            itemsIndexed(lyrics.synced, key = { index, _ -> index }) { index, line ->
                val active = index == current
                Column(Modifier.standOut(active)) {
                    LyricLineText(line, active, past = index < current, position, onClick = { onSeek(line.timeMs) })
                    translations?.at(index)?.forEach { Translated(it) }
                }
            }
        }
    }
}

@Composable
private fun LyricLineText(line: LyricLine, active: Boolean, past: Boolean, position: LongState, onClick: () -> Unit) {
    val base = MaterialTheme.colorScheme.onBackground
    val color by animateColorAsState(
        when {
            active -> base
            past -> base.copy(alpha = PAST_ALPHA)
            else -> base.copy(alpha = UPCOMING_ALPHA)
        },
        label = "lyricColor",
    )
    // Karaoke: con el tiempo de cada palabra, el resaltado corre sobre las letras mientras se cantan.
    val karaoke = active && line.words.isNotEmpty()
    val wholeWords = LocalEcoMode.current
    var layout by remember(line) { mutableStateOf<TextLayoutResult?>(null) }
    val highlight = if (karaoke) {
        Modifier.sungHighlight({ layout }) { line.sungChars(position.longValue, wholeWords) }
    } else {
        Modifier
    }
    Text(
        text = line.text.ifBlank { "♪" },
        style = MaterialTheme.typography.headlineSmall,
        // El mismo grosor en todas: al cambiar, la línea se acomodaba distinto y la lista daba un salto.
        fontWeight = FontWeight.Bold,
        color = if (karaoke) base else color,
        onTextLayout = { layout = it },
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 2.dp)
            .then(highlight),
    )
}

/** La línea que se canta, a tamaño completo; las demás, un poco más chicas. */
@Composable
private fun Modifier.standOut(active: Boolean): Modifier {
    if (LocalEcoMode.current) return this
    val scale by animateFloatAsState(if (active) 1f else RESTING_SCALE, spring(stiffness = Spring.StiffnessLow), label = "lyricScale")
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
        transformOrigin = TransformOrigin(if (rtl) 1f else 0f, CENTER)
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 8.dp),
    )
}

/** Las líneas se desvanecen arriba y abajo en vez de cortarse en seco. */
private fun Modifier.fadingEdges(): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.Transparent,
                FADE to Color.Black,
                1f - FADE to Color.Black,
                1f to Color.Transparent,
            ),
            blendMode = BlendMode.DstIn,
        )
    }

private const val FADE = 0.12f
private const val CENTER_FRACTION = 3
private const val PAST_ALPHA = 0.35f
private const val RESTING_SCALE = 0.93f
private const val CENTER = 0.5f
private const val TRANSLATION_ALPHA = 0.85f
