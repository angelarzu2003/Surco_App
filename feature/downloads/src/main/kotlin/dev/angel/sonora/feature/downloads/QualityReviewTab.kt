package dev.angel.sonora.feature.downloads

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.streaming.QualityReview
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.component.NoteAction
import dev.angel.sonora.core.ui.component.NoteCard
import dev.angel.sonora.core.ui.component.PrimaryButton
import dev.angel.sonora.core.ui.component.SecondaryButton
import dev.angel.sonora.core.ui.component.SonoraDialog
import dev.angel.sonora.core.ui.format.formatStorage
import dev.angel.sonora.core.ui.format.songCount
import dev.angel.sonora.core.ui.glass.GlassCard
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.performance.LocalEcoMode
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.downloads.R as DownloadsR

/** La pestaña "Analizar": cómo está tu música, por dónde va la búsqueda y qué hacer ahora. */
@Composable
internal fun QualityReviewTab(state: ImproveQualityUiState, actions: ImproveQualityActions, onChoose: () -> Unit) {
    val side = Modifier.padding(horizontal = Dimens.ScreenPadding)
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = 8.dp, bottom = LocalFloatingBarsPadding.current + BUTTONS_SPACE),
            verticalArrangement = Arrangement.spacedBy(Dimens.ItemSpacing),
        ) {
            MusicCard(state.review)
            if (state.connection.downloadedOnly) DownloadedOnlyNote(side)
            ReviewCard(state)
            if (state.leftovers.isNotEmpty()) LeftoversNote(state.leftovers, actions.removeDownloads, side)
        }
        ReviewButtons(state, actions, onChoose, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun MusicCard(review: QualityReview) {
    GlassCard {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(
                stringResource(DownloadsR.string.improve_music, songCount(review.songs)),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() },
            )
            QualityLevels(review.levels)
        }
    }
}

@Composable
private fun ReviewCard(state: ImproveQualityUiState) {
    val colors = MaterialTheme.colorScheme
    val words = stepWords(state)
    val found = state.choices.size
    GlassCard {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (state.review.reviewed > 0 || state.step == ReviewStep.SEARCHING) {
                ReviewRing(state.review, Modifier.padding(top = 4.dp, bottom = 8.dp))
            }
            Text(
                words.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            if (!words.detail.isNullOrBlank()) {
                Text(
                    words.detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            if (found > 0 && state.step != ReviewStep.DONE) {
                Text(
                    pluralStringResource(DownloadsR.plurals.improve_found, found, found),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.primary,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                )
            }
            if (words.explanation != null) {
                Text(
                    words.explanation,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

/** Lo que se lee en la tarjeta de la búsqueda. */
private class StepWords(val title: String, val explanation: String?, val detail: String? = null)

@Composable
private fun stepWords(state: ImproveQualityUiState): StepWords {
    val review = state.review
    val left = review.total - review.reviewed
    val found = state.choices.size
    return when (state.step) {
        ReviewStep.NOTHING_TO_IMPROVE -> StepWords(
            stringResource(DownloadsR.string.improve_nothing_title),
            stringResource(DownloadsR.string.improve_nothing_text),
        )

        ReviewStep.NOT_STARTED -> StepWords(
            stringResource(DownloadsR.string.improve_idle_title),
            pluralStringResource(DownloadsR.plurals.improve_idle_text, left, left),
        )

        ReviewStep.SEARCHING -> StepWords(
            review.current?.let { stringResource(DownloadsR.string.improve_searching, it.title) }
                ?: stringResource(DownloadsR.string.improve_starting),
            stringResource(DownloadsR.string.improve_slow),
            detail = review.current?.artist,
        )

        ReviewStep.WAITING_NETWORK -> waitingWords(state.connection.wifiOnly)

        ReviewStep.RESTING -> StepWords(
            stringResource(DownloadsR.string.improve_resting_title),
            stringResource(DownloadsR.string.improve_resting_text),
        )

        ReviewStep.PAUSED -> StepWords(
            stringResource(DownloadsR.string.improve_paused_title),
            pluralStringResource(DownloadsR.plurals.improve_paused_text, left, left),
        )

        ReviewStep.DONE -> StepWords(
            if (found > 0) {
                pluralStringResource(DownloadsR.plurals.improve_done_found, found, found)
            } else {
                stringResource(DownloadsR.string.improve_done_none)
            },
            stringResource(DownloadsR.string.improve_done_flac),
        )
    }
}

@Composable
private fun waitingWords(wifi: Boolean) = if (wifi) {
    StepWords(stringResource(DownloadsR.string.improve_wifi_title), stringResource(DownloadsR.string.improve_wifi_text))
} else {
    StepWords(stringResource(DownloadsR.string.improve_offline_title), stringResource(DownloadsR.string.improve_offline_text))
}

/** Cuántas van de las que podrían mejorar. */
@Composable
private fun ReviewRing(review: QualityReview, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val done = if (review.total == 0) 0f else review.reviewed.toFloat() / review.total
    val shown by animateFloatAsState(done, if (LocalEcoMode.current) snap() else tween(RING_MS), label = "aro")
    val track = colors.onSurface.copy(alpha = RING_TRACK)
    val ends = listOf(colors.primary, colors.tertiary)
    Box(
        modifier.size(RING_SIZE).semantics(mergeDescendants = true) { progressBarRangeInfo = ProgressBarRangeInfo(done, 0f..1f) },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = Stroke(RING_STROKE.toPx(), cap = StrokeCap.Round)
            val corner = Offset(stroke.width / 2, stroke.width / 2)
            val inside = Size(size.width - stroke.width, size.height - stroke.width)
            drawArc(track, 0f, FULL_TURN, useCenter = false, topLeft = corner, size = inside, style = stroke)
            val color = Brush.linearGradient(ends, start = Offset(0f, size.height), end = Offset(size.width, 0f))
            if (shown > 0f) drawArc(color, FROM_TOP, FULL_TURN * shown, useCenter = false, topLeft = corner, size = inside, style = stroke)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                stringResource(R.string.version_progress, (done * PERCENT).toInt()),
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                stringResource(DownloadsR.string.improve_done_of, review.reviewed, review.total),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

/** La acción de la búsqueda y, si ya hay de cuáles escoger, el paso a "Elegir". */
@Composable
private fun ReviewButtons(
    state: ImproveQualityUiState,
    actions: ImproveQualityActions,
    onChoose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val found = state.choices.size
    val online = !state.connection.downloadedOnly
    val label = when (state.step) {
        ReviewStep.NOTHING_TO_IMPROVE -> null
        ReviewStep.NOT_STARTED -> DownloadsR.string.improve_analyze
        ReviewStep.SEARCHING, ReviewStep.WAITING_NETWORK -> DownloadsR.string.improve_pause
        ReviewStep.RESTING, ReviewStep.PAUSED -> DownloadsR.string.improve_resume
        ReviewStep.DONE -> DownloadsR.string.improve_again
    }
    val pauses = label == DownloadsR.string.improve_pause
    val act = { if (pauses) actions.pause() else actions.analyze(state.step == ReviewStep.DONE) }
    BottomButtons(modifier) {
        if (label != null) {
            val text: @Composable RowScope.() -> Unit = { Text(stringResource(label), maxLines = 1) }
            val size = Modifier.weight(1f)
            // Lo principal es empezar o seguir; cuando ya hay de cuáles escoger, verlas.
            if (found > 0 || pauses) SecondaryButton(act, size, pauses || online, text) else PrimaryButton(act, size, online, text)
        }
        if (found > 0) {
            PrimaryButton(onChoose, Modifier.weight(CHOOSE_WEIGHT)) {
                Text(pluralStringResource(DownloadsR.plurals.improve_see, found, found), maxLines = 1)
            }
        }
    }
}

/** Fijos abajo, encima del reproductor chico y de la barra de la app. */
@Composable
internal fun BottomButtons(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = Dimens.ScreenPadding)
            .padding(bottom = LocalFloatingBarsPadding.current + 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
private fun DownloadedOnlyNote(modifier: Modifier = Modifier) {
    val actions = LocalTrackActions.current
    NoteCard(
        icon = Icons.Rounded.CloudOff,
        text = stringResource(R.string.downloaded_only_notice),
        modifier = modifier,
        action = NoteAction(stringResource(R.string.downloaded_only_turn_off), actions::listenOnline),
    )
}

/** Los archivos que ya se cambiaron por uno mejor y no se borraron solos: casi siempre porque Android quiere que se acepte. */
@Composable
internal fun LeftoversNote(leftovers: List<Track>, onRemoveDownloads: (List<Track>) -> Unit, modifier: Modifier = Modifier) {
    val actions = LocalTrackActions.current
    var asking by remember { mutableStateOf(false) }
    val delete = {
        onRemoveDownloads(leftovers)
        // Los del teléfono los borra Android, que pide su propio permiso.
        actions.deleteFromDevice(leftovers.filter { !it.isRemote })
    }
    val count = leftovers.size
    val size = formatStorage(leftovers.sumOf { it.sizeBytes ?: 0 })
    NoteCard(
        icon = Icons.Rounded.DeleteSweep,
        text = pluralStringResource(DownloadsR.plurals.improve_leftovers, count, count, size),
        modifier = modifier,
        action = NoteAction(
            stringResource(DownloadsR.string.improve_leftovers_delete),
            onClick = { if (leftovers.any { it.isRemote }) asking = true else delete() },
        ),
    )
    if (asking) {
        SonoraDialog(
            onDismissRequest = { asking = false },
            title = { Text(pluralStringResource(DownloadsR.plurals.improve_leftovers_title, count, count)) },
            text = { Text(stringResource(DownloadsR.string.improve_leftovers_message)) },
            confirmButton = {
                TextButton(onClick = {
                    asking = false
                    delete()
                }) { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

/** Lo que ocupan los botones de abajo, para que lo último de la lista no quede tapado. */
internal val BUTTONS_SPACE = 84.dp

/** Con el reproductor chico y los botones de abajo, la tarjeta completa cabe sin deslizar en una pantalla normal. */
private val RING_SIZE = 116.dp
private val RING_STROKE = 8.dp
private const val RING_TRACK = 0.10f
private const val RING_MS = 600
private const val FULL_TURN = 360f
private const val FROM_TOP = -90f
private const val PERCENT = 100
private const val CHOOSE_WEIGHT = 1.6f
