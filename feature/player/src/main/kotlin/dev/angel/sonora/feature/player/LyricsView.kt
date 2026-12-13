package dev.angel.sonora.feature.player

import androidx.compose.animation.animateColorAsState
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.domain.model.LyricLine
import dev.angel.sonora.core.domain.model.Lyrics
import dev.angel.sonora.core.domain.model.LyricsSource
import dev.angel.sonora.core.domain.model.TranslationResult
import dev.angel.sonora.core.ui.component.SkeletonLines
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.feature.player.R

/**
 * Letra a pantalla completa (extra "Letras y karaoke" del plan): la línea actual resaltada y centrada,
 * desplazamiento automático, tocar una línea salta a ese momento; palabra por palabra si el LRC lo trae.
 */
@Composable
internal fun LyricsView(
    state: LyricsUiState,
    positionMs: Long,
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
) {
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

                is LyricsUiState.Ready -> LyricsContent(state.lyrics, positionMs, onSeek, lines)
            }
        }
        (state as? LyricsUiState.Ready)?.let { Note(stringResource(creditOf(it.lyrics.source))) }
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
private fun LyricsContent(lyrics: Lyrics, positionMs: Long, onSeek: (Long) -> Unit, translations: LineExtras?) {
    when {
        lyrics.instrumental && !lyrics.isSynced -> Note(stringResource(R.string.lyrics_instrumental))

        lyrics.isSynced -> SyncedLyrics(lyrics, positionMs, onSeek, translations)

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
private fun SyncedLyrics(lyrics: Lyrics, positionMs: Long, onSeek: (Long) -> Unit, translations: LineExtras?) {
    val current = lyrics.lineAt(positionMs)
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
                Column {
                    LyricLineText(line, active = index == current, past = index < current, positionMs = positionMs, onClick = {
                        onSeek(line.timeMs)
                    })
                    translations?.at(index)?.forEach { Translated(it) }
                }
            }
        }
    }
}

@Composable
private fun LyricLineText(line: LyricLine, active: Boolean, past: Boolean, positionMs: Long, onClick: () -> Unit) {
    val base = MaterialTheme.colorScheme.onBackground
    val color by animateColorAsState(
        when {
            active -> base
            past -> base.copy(alpha = PAST_ALPHA)
            else -> base.copy(alpha = UPCOMING_ALPHA)
        },
        label = "lyricColor",
    )
    val text = if (active && line.words.isNotEmpty()) {
        // Karaoke: las palabras que ya sonaron, en color pleno; las que faltan, tenues.
        buildAnnotatedString {
            line.words.forEach { word ->
                withStyle(
                    SpanStyle(
                        color = if (word.timeMs <=
                            positionMs
                        ) {
                            base
                        } else {
                            base.copy(alpha = UPCOMING_ALPHA)
                        },
                    ),
                ) { append(word.text) }
            }
        }
    } else {
        buildAnnotatedString { withStyle(SpanStyle(color = color)) { append(line.text.ifBlank { "♪" }) } }
    }
    Text(
        text = text,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(vertical = 2.dp),
    )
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
private const val UPCOMING_ALPHA = 0.55f
private const val TRANSLATION_ALPHA = 0.85f
