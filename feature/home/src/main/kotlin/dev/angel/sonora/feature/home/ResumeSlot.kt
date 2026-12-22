package dev.angel.sonora.feature.home

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.PlaybackProgress
import dev.angel.sonora.core.ui.flight.LocalArtworkFlight
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/** Lo que Inicio necesita para la tarjeta "Sigue donde te quedaste"; por defecto, sin tarjeta. */
@Stable
class ResumeSlot(
    /** La última canción en pausa (se conserva mientras la tarjeta se cierra); null: no hay ninguna. */
    val song: ResumeSong? = null,
    val visible: Boolean = false,
    val progress: Flow<PlaybackProgress> = emptyFlow(),
    val onResume: () -> Unit = {},
    val onOpen: () -> Unit = {},
)

/**
 * La tarjeta sale al abrir Inicio (o volver a él) con una canción en pausa y se va cuando empieza a sonar. Si después se
 * pausa sin salir de Inicio no vuelve a salir: empujaría la lista mientras se está usando.
 */
@Composable
internal fun rememberResumeSlot(viewModel: ResumeViewModel, onOpenPlayer: () -> Unit): ResumeSlot {
    val song by viewModel.song.collectAsStateWithLifecycle()
    var dismissed by remember { mutableStateOf(false) }
    val playing = song?.playing == true
    LifecycleStartEffect(Unit) {
        dismissed = viewModel.song.value?.playing == true
        onStopOrDispose { }
    }
    LaunchedEffect(playing) { if (playing) dismissed = true }
    return ResumeSlot(song, visible = song != null && !playing && !dismissed, viewModel.progress, viewModel::resume, onOpenPlayer)
}

/** Avisa si la portada de la tarjeta está a la vista: si no, viaja al mini reproductor. */
@Composable
internal fun ReportResumeCard(list: LazyListState, visible: Boolean) {
    val flight = LocalArtworkFlight.current ?: return
    val shown by rememberUpdatedState(visible)
    val hiddenAtPx = with(LocalDensity.current) { HIDDEN_AT.toPx() }
    LaunchedEffect(flight, list) {
        snapshotFlow {
            val card = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == RESUME_KEY }
            shown && card != null && card.offset > -hiddenAtPx
        }.collect { flight.heroOnScreen = it }
    }
    DisposableEffect(flight) { onDispose { flight.heroOnScreen = false } }
}

internal const val RESUME_KEY = "resume"

/** Lo que se desliza la tarjeta bajo el encabezado antes de que su portada se vaya al mini reproductor. */
private val HIDDEN_AT = 45.dp
