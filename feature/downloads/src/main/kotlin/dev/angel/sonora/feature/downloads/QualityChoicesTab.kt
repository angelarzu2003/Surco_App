package dev.angel.sonora.feature.downloads

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.domain.model.AudioCodec
import dev.angel.sonora.core.domain.model.DownloadSpaceProblem
import dev.angel.sonora.core.domain.model.QualityClassifier
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.streaming.QualityOption
import dev.angel.sonora.core.domain.streaming.VersionDownload
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.component.EmptyState
import dev.angel.sonora.core.ui.component.PrimaryButton
import dev.angel.sonora.core.ui.component.VersionDownloadStatus
import dev.angel.sonora.core.ui.format.formatStorage
import dev.angel.sonora.core.ui.format.joinSubtitle
import dev.angel.sonora.core.ui.format.qualityLevelLabel
import dev.angel.sonora.core.ui.glass.GlassCard
import dev.angel.sonora.core.ui.glass.LiquidButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.downloads.R as DownloadsR

/** La pestaña "Elegir": de cuáles bajar la versión mejor y en qué calidad. Llegan todas palomeadas y en la más alta. */
@Composable
internal fun QualityChoicesTab(state: ImproveQualityUiState, actions: ImproveQualityActions, onAnalyze: () -> Unit) {
    if (state.choices.isEmpty()) {
        NothingToChoose(state, actions, onAnalyze)
        return
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = Dimens.ScreenPadding,
                top = 8.dp,
                end = Dimens.ScreenPadding,
                bottom = LocalFloatingBarsPadding.current + BUTTONS_SPACE,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (state.anyAvailable) item(key = "filters") { ChoiceFilters(state, actions) }
            item(key = "note") { ChoiceNotes(fewerKbps = state.choices.any { it.hasFewerKbps }) }
            items(state.choices, key = { it.id.value }) { choice ->
                ChoiceRow(
                    choice = choice,
                    onToggle = { actions.toggle(choice.id) },
                    onPick = { actions.pick(choice.id, it) },
                    modifier = Modifier.animateItem(),
                )
            }
            if (state.leftovers.isNotEmpty()) item(key = "leftovers") { LeftoversNote(state.leftovers, actions.removeDownloads) }
        }
        if (state.selected.isNotEmpty()) DownloadBar(state, actions.download, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun NothingToChoose(state: ImproveQualityUiState, actions: ImproveQualityActions, onAnalyze: () -> Unit) {
    val searched = state.step == ReviewStep.DONE || state.step == ReviewStep.NOTHING_TO_IMPROVE
    Column(Modifier.fillMaxSize().padding(bottom = LocalFloatingBarsPadding.current)) {
        if (state.leftovers.isNotEmpty()) {
            LeftoversNote(state.leftovers, actions.removeDownloads, Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp))
        }
        EmptyState(
            icon = Icons.Rounded.HighQuality,
            title = stringResource(if (searched) DownloadsR.string.improve_none_title else DownloadsR.string.improve_empty_title),
            message = stringResource(if (searched) DownloadsR.string.improve_none_text else DownloadsR.string.improve_empty_text),
            modifier = Modifier.weight(1f),
            action = if (searched) {
                null
            } else {
                { PrimaryButton(onClick = onAnalyze) { Text(stringResource(DownloadsR.string.improve_go_analyze)) } }
            },
        )
    }
}

/** Qué pasa al descargar y, si alguna mejora con menos kbps ([fewerKbps]: "AAC 129 → Opus 128"), por qué no es un error. */
@Composable
private fun ChoiceNotes(fewerKbps: Boolean) {
    val notes = listOfNotNull(DownloadsR.string.improve_note, DownloadsR.string.improve_note_kbps.takeIf { fewerKbps })
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        notes.forEach { note ->
            Text(
                stringResource(note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** "Todas" y la calidad para todas. */
@Composable
private fun ChoiceFilters(state: ImproveQualityUiState, actions: ImproveQualityActions) {
    val all = ToggleableState(state.allSelected)
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LiquidButton(actions.toggleAll, Modifier.semantics { toggleableState = all }) {
            SelectionMark(state.allSelected)
            Text(stringResource(DownloadsR.string.improve_all), style = MaterialTheme.typography.labelLarge)
        }
        LimitPicker(state.levels, state.limit, actions.limitTo)
    }
}

@Composable
private fun LimitPicker(levels: List<QualityLevel>, limit: QualityLevel?, onLimit: (QualityLevel?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val current = limit?.let { qualityLevelLabel(it) } ?: stringResource(DownloadsR.string.improve_highest_inline)
    Box {
        LiquidButton(onClick = { open = true }) {
            Text(stringResource(DownloadsR.string.improve_limit, current), style = MaterialTheme.typography.labelLarge)
            Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            (listOf(null) + levels).forEach { level ->
                val label = level?.let { qualityLevelLabel(it) } ?: stringResource(DownloadsR.string.improve_highest)
                LevelItem(label, detail = null, selected = level == limit) {
                    open = false
                    onLimit(level)
                }
            }
        }
    }
}

@Composable
private fun ChoiceRow(choice: SongChoice, onToggle: () -> Unit, onPick: (QualityLevel) -> Unit, modifier: Modifier = Modifier) {
    val song = choice.song
    val version = song.version
    GlassCard(
        modifier
            .clip(RoundedCornerShape(Dimens.GlassCorner))
            .toggleable(choice.selected, enabled = song.available, role = Role.Checkbox, onValueChange = { onToggle() }),
        inset = 0.dp,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .alpha(if (choice.selected || !song.available) 1f else NOT_SELECTED),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (song.available) SelectionMark(choice.selected)
            Artwork(song.track.artworkUri, contentDescription = null, modifier = Modifier.size(ARTWORK_SIZE))
            Column(Modifier.weight(1f)) {
                SongName(song.track)
                FromTo(shortFormat(song.track), shortFormat(choice.option.candidate))
                if (version == VersionDownload.Failed) {
                    Text(
                        stringResource(R.string.version_failed),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            if (version != null && !song.available) VersionDownloadStatus(version) else LevelPicker(choice, onPick)
        }
    }
}

/** El artista va en su línea: junto al título, uno largo no lo dejaba leer. */
@Composable
private fun SongName(track: Track) {
    Text(track.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (track.artist.isNotBlank()) {
        Text(
            track.artist,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** "MP3 128 → Opus 160". */
@Composable
private fun FromTo(from: String, to: String) {
    val colors = MaterialTheme.colorScheme
    val better = lerp(colors.tertiary, colors.onSurface, READABLE)
    val spoken = stringResource(DownloadsR.string.improve_from_to, from, to)
    Text(
        buildAnnotatedString {
            append("$from → ")
            withStyle(SpanStyle(color = better, fontWeight = FontWeight.SemiBold)) { append(to) }
        },
        style = MaterialTheme.typography.bodyMedium,
        color = colors.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.semantics { contentDescription = spoken },
    )
}

/** La calidad de esta canción; si solo hay una que escoger, se lee y ya. */
@Composable
private fun LevelPicker(choice: SongChoice, onPick: (QualityLevel) -> Unit) {
    val options = choice.song.options
    val label = qualityLevelLabel(choice.option.candidate.quality).orEmpty()
    if (options.size < 2) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    var open by remember { mutableStateOf(false) }
    val change = stringResource(DownloadsR.string.improve_change)
    Box {
        Row(
            Modifier
                .minimumInteractiveComponentSize()
                .clip(CircleShape)
                .border(0.5.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = CHIP_BORDER), CircleShape)
                .clickable(onClickLabel = change, role = Role.DropdownList) { open = true }
                .heightIn(min = 36.dp)
                .padding(start = 14.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                LevelItem(qualityLevelLabel(option.candidate.quality).orEmpty(), option.detail(), selected = option == choice.option) {
                    open = false
                    onPick(option.candidate.quality)
                }
            }
        }
    }
}

@Composable
private fun LevelItem(label: String, detail: String?, selected: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = {
            Column {
                Text(label)
                if (detail != null) {
                    Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        trailingIcon = if (selected) {
            { Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary) }
        } else {
            null
        },
        onClick = onClick,
        modifier = Modifier.semantics { this.toggleableState = ToggleableState(selected) },
    )
}

@Composable
private fun SelectionMark(selected: Boolean) {
    val colors = MaterialTheme.colorScheme
    Icon(
        if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
        contentDescription = null,
        tint = if (selected) colors.primary else colors.onSurfaceVariant,
    )
}

/** "Descargar 21 · 412 MB" y, si no van a caber, el aviso antes de empezar. */
@Composable
private fun DownloadBar(state: ImproveQualityUiState, onDownload: () -> Unit, modifier: Modifier = Modifier) {
    val count = state.selected.size
    val size = formatStorage(state.selectedBytes)
    val problem = state.spaceProblem
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (problem != null) {
            GlassCard {
                Text(
                    stringResource(
                        when (problem) {
                            DownloadSpaceProblem.LOW_SPACE -> DownloadsR.string.improve_no_space
                            DownloadSpaceProblem.LIMIT_REACHED -> DownloadsR.string.improve_over_limit
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
        BottomButtons {
            PrimaryButton(onDownload, Modifier.weight(1f)) {
                Icon(Icons.Rounded.Download, contentDescription = null)
                Text(
                    when {
                        state.sizeKnown -> stringResource(DownloadsR.string.improve_download, count, size)
                        state.selectedBytes == 0L -> stringResource(DownloadsR.string.improve_download_count, count)
                        else -> stringResource(DownloadsR.string.improve_download_more, count, size)
                    },
                )
            }
        }
    }
}

/** "FLAC 16/44 · 28 MB". */
private fun QualityOption.detail(): String = joinSubtitle(shortFormat(candidate), sizeBytes?.let(::formatStorage))

private fun shortFormat(track: Track): String = shortFormat(track.codec, track.realKbps, track.bitDepth, track.sampleRateHz)

/** Lo que dice el archivo; si no lo dice, lo que pesa entre lo que dura. */
private val Track.realKbps: Int? get() = bitrateKbps ?: QualityClassifier.estimateBitrateKbps(sizeBytes, durationMs)

private val SongChoice.hasFewerKbps: Boolean
    get() = (option.candidate.bitrateKbps ?: Int.MAX_VALUE) < (song.track.realKbps ?: 0)

private fun shortFormat(format: StreamCandidate): String =
    shortFormat(format.codec, format.bitrateKbps, format.bitDepth, format.sampleRateHz)

/** Lo justo para comparar dos versiones: "MP3 128", "Opus 160", "FLAC 24/96". */
internal fun shortFormat(codec: AudioCodec, kbps: Int?, bits: Int?, hz: Int?): String {
    val detail = when {
        !codec.isLossless -> kbps?.toString()
        bits != null && hz != null -> "$bits/${hz / HZ_PER_KHZ}"
        else -> null
    }
    return listOfNotNull(codec.displayName, detail).joinToString(" ").trim()
}

private const val HZ_PER_KHZ = 1_000
private const val NOT_SELECTED = 0.55f
private const val READABLE = 0.4f
private const val CHIP_BORDER = 0.25f
private val ARTWORK_SIZE = 46.dp
