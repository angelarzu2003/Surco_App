package dev.angel.sonora.feature.player

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.PlaybackState
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.format.artistOrUnknown
import dev.angel.sonora.feature.player.R as PlayerR

/**
 * Línea de avance sin círculo (como YouTube Music): una línea fina que se llena hacia la derecha. Se toca o se arrastra
 * en una franja invisible más alta para que sea fácil de agarrar; mientras se arrastra se engrosa un poco.
 */
@Composable
internal fun SeekLine(
    fraction: Float,
    enabled: Boolean,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
) {
    var dragging by remember { mutableStateOf(false) }
    val thickness by animateDpAsState(if (dragging) SEEK_DRAGGING else SEEK_THICKNESS, label = "seekLine")
    val color = LocalContentColor.current
    Box(
        modifier
            .fillMaxWidth()
            .height(SEEK_TOUCH)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                if (enabled) {
                    setProgress { value ->
                        onDrag(value)
                        onDragEnd()
                        true
                    }
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    onDrag((offset.x / size.width).coerceIn(0f, 1f))
                    onDragEnd()
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        dragging = true
                        onDrag((offset.x / size.width).coerceIn(0f, 1f))
                    },
                    onDragEnd = {
                        dragging = false
                        onDragEnd()
                    },
                    onDragCancel = {
                        dragging = false
                        onDragEnd()
                    },
                ) { change, _ ->
                    change.consume()
                    onDrag((change.position.x / size.width).coerceIn(0f, 1f))
                }
            }
            .drawBehind {
                val y = size.height / 2
                val stroke = thickness.toPx()
                drawLine(color.copy(alpha = TRACK_ALPHA), Offset(0f, y), Offset(size.width, y), stroke, StrokeCap.Round)
                if (fraction > 0f) drawLine(color, Offset(0f, y), Offset(size.width * fraction, y), stroke, StrokeCap.Round)
            },
    )
}

/** La rayita: arrastrarla hacia arriba (o tocarla) abre la lista; con la lista abierta, hacia abajo la cierra. */
@Composable
internal fun QueueGrip(onOpen: () -> Unit, opensUp: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit = {}) {
    val label = stringResource(if (opensUp) PlayerR.string.player_up_next else PlayerR.string.player_queue_close)
    Column(
        modifier
            .fillMaxWidth()
            .clickable(onClickLabel = label, onClick = onOpen)
            .pointerInput(opensUp) {
                val threshold = GRIP_THRESHOLD.toPx()
                var total = 0f
                detectVerticalDragGestures(
                    onDragStart = { total = 0f },
                    onDragEnd = { if (if (opensUp) total < -threshold else total > threshold) onOpen() },
                ) { change, dy ->
                    change.consume()
                    total += dy
                }
            }
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(GRIP_WIDTH, GRIP_HEIGHT)
                .clip(RoundedCornerShape(GRIP_HEIGHT))
                .background(LocalContentColor.current.copy(alpha = GRIP_ALPHA)),
        )
        content()
    }
}

/**
 * La lista abierta dentro del reproductor: arriba la canción en chico (la portada llega aquí con una animación) y
 * debajo un panel con Guardar, Descargar, los filtros y la cola completa.
 */
@Composable
internal fun ExpandedQueue(
    state: PlaybackState,
    artworkModifier: Modifier,
    onPlayPause: () -> Unit,
    onPlay: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
    onRemove: (Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    queue: QueueViewModel = hiltViewModel(),
) {
    val current = state.current
    val tracks by queue.tracks.collectAsStateWithLifecycle()
    val filter by queue.filter.collectAsStateWithLifecycle()
    val visible by queue.visible.collectAsStateWithLifecycle()
    val actions = LocalTrackActions.current
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(artworkModifier.size(SMALL_ARTWORK).clip(RoundedCornerShape(SMALL_CORNER))) {
                Artwork(current?.artworkUri, null, Modifier.size(SMALL_ARTWORK), shape = RoundedCornerShape(SMALL_CORNER))
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(current?.title.orEmpty(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    artistOrUnknown(current?.artist.orEmpty()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onPlayPause) {
                if (state.isPlaying) {
                    Icon(Icons.Rounded.Pause, stringResource(PlayerR.string.player_pause))
                } else {
                    Icon(Icons.Rounded.PlayArrow, stringResource(PlayerR.string.player_play))
                }
            }
        }
        val panel = MaterialTheme.colorScheme.surfaceContainer
        Surface(color = panel, shape = RoundedCornerShape(topStart = PANEL_CORNER, topEnd = PANEL_CORNER), modifier = Modifier.weight(1f)) {
            Column {
                QueueGrip(onOpen = onClose, opensUp = false)
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    QueueHeading(state.queueTitle, Modifier.weight(1f))
                    // Lo de internet: "Guardar" lo pone en una lista sin descargar; "Descargar" lo baja.
                    OutlinedButton(onClick = { actions.saveToPlaylist(tracks.tracks) }, enabled = tracks.tracks.isNotEmpty()) {
                        Icon(Icons.Rounded.PlaylistAdd, null, Modifier.size(18.dp))
                        Text(stringResource(PlayerR.string.player_queue_save), Modifier.padding(start = 6.dp))
                    }
                    if (tracks.notDownloaded.isNotEmpty()) {
                        IconButton(onClick = { actions.download(tracks.notDownloaded) }) {
                            Icon(Icons.Rounded.Download, stringResource(PlayerR.string.player_queue_download))
                        }
                    }
                }
                InfiniteMixRow(state, Modifier.padding(horizontal = 16.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    QueueFilter.entries.forEach { option ->
                        FilterChip(selected = filter == option, onClick = {
                            queue.setFilter(option)
                        }, label = { Text(stringResource(option.label)) })
                    }
                }
                QueueList(
                    state = state,
                    onPlay = onPlay,
                    onMove = onMove,
                    onRemove = onRemove,
                    rowColor = panel,
                    visible = visible,
                )
            }
        }
    }
}

private val QueueFilter.label: Int
    get() = when (this) {
        QueueFilter.ALL -> PlayerR.string.player_queue_all
        QueueFilter.KNOWN -> PlayerR.string.player_queue_known
        QueueFilter.DISCOVER -> PlayerR.string.player_queue_discover
    }

private val SEEK_THICKNESS = 3.dp
private val SEEK_DRAGGING = 5.dp
private val SEEK_TOUCH = 24.dp
private const val TRACK_ALPHA = 0.25f
private val GRIP_WIDTH = 36.dp
private val GRIP_HEIGHT = 4.dp
private const val GRIP_ALPHA = 0.5f
private val GRIP_THRESHOLD = 48.dp
private val SMALL_ARTWORK = 48.dp
private val SMALL_CORNER = 6.dp
private val PANEL_CORNER = 20.dp

/** "Reproduciendo de / Nectar" como en YouTube Music; sin nombre, "A continuación". */
@Composable
internal fun QueueHeading(title: String?, modifier: Modifier = Modifier) {
    if (title == null) {
        Text(stringResource(PlayerR.string.player_up_next), style = MaterialTheme.typography.titleMedium, modifier = modifier)
        return
    }
    Column(modifier) {
        Text(
            stringResource(PlayerR.string.player_playing_from),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
