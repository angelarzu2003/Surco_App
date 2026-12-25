package dev.angel.sonora.feature.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.MixOrder
import dev.angel.sonora.core.domain.playback.PlaybackController
import dev.angel.sonora.core.domain.recommendation.TrackFeaturesStore
import dev.angel.sonora.core.domain.repository.SettingsRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** "Ordenar para mezclar" en la cola (solo con Automix): lo que viene, por tonalidad, tempo y energía. */
@HiltViewModel
class QueueMixViewModel @Inject constructor(
    private val controller: PlaybackController,
    private val features: TrackFeaturesStore,
    settings: SettingsRepository,
) : ViewModel(screenScope()) {

    val automix: StateFlow<Boolean> = settings.settings.map { it.automix }
        .keepTrying()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), false)

    fun orderForMix() {
        viewModelScope.launch {
            val state = controller.state.value
            val current = state.currentIndex
            if (current < 0) return@launch
            val upcoming = state.queue.drop(current + 1)
            val order = MixOrder.order(
                state.queue.getOrNull(current)?.let { features.get(it.trackId) },
                upcoming.map { it.key to features.get(it.trackId) },
            )
            // Se aplica como movimientos de la cola (los mismos que al arrastrar), simulándolos para saber índices.
            val keys = state.queue.map { it.key }.toMutableList()
            order.forEachIndexed { offset, key ->
                val target = current + 1 + offset
                val from = keys.indexOf(key)
                if (from >= 0 && from != target) {
                    controller.moveQueueItem(from, target)
                    keys.add(target, keys.removeAt(from))
                }
            }
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
