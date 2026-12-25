package dev.angel.sonora.feature.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.repository.LyricsOffsets
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Adelantar o atrasar la letra de la canción que suena; se recuerda para la próxima vez. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LyricsOffsetViewModel @Inject constructor(private val offsets: LyricsOffsets) : ViewModel(screenScope()) {

    private val track = MutableStateFlow<TrackId?>(null)

    /** Varios toques seguidos suman uno sobre otro, aunque el anterior todavía se esté guardando. */
    private val writing = Mutex()

    /** Cuántos ms va adelantada (+) o atrasada (−). */
    val offset: StateFlow<Long> = track
        .flatMapLatest { id -> if (id == null) flowOf(0L) else offsets.observe(id) }
        .keepTrying()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(LyricsTranslationViewModel.STOP_TIMEOUT_MS), 0L)

    fun show(id: TrackId?) {
        track.value = id
    }

    fun shift(deltaMs: Long) = change { (it + deltaMs).coerceIn(-MAX_MS, MAX_MS) }

    fun reset() = change { 0L }

    private fun change(next: (Long) -> Long) {
        val id = track.value ?: return
        viewModelScope.launch { writing.withLock { offsets.set(id, next(offsets.observe(id).first())) } }
    }

    companion object {
        /** Cada toque: medio segundo se nota y no hay que tocar mil veces. */
        const val STEP_MS = 500L

        /** Más que esto ya es la letra de otra versión: mejor buscar otra. */
        const val MAX_MS = 30_000L
    }
}
