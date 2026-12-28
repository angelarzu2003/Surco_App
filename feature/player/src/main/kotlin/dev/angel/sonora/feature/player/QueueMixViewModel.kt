package dev.angel.sonora.feature.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.MixOrder
import dev.angel.sonora.core.domain.playback.PlayQueue
import dev.angel.sonora.core.domain.playback.PlaybackController
import dev.angel.sonora.core.domain.recommendation.TrackFeaturesStore
import dev.angel.sonora.core.domain.repository.SettingsRepository
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** "Ordenar para mezclar" en la cola (solo con Automix): lo que viene, por tonalidad, tempo y energía. */
@HiltViewModel
class QueueMixViewModel @Inject constructor(
    private val controller: PlaybackController,
    private val queue: PlayQueue,
    private val features: TrackFeaturesStore,
    settings: SettingsRepository,
) : ViewModel(screenScope()) {

    val automix: StateFlow<Boolean> = settings.settings.map { it.automix }
        .keepTrying()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), false)

    /**
     * Con cientos de canciones son miles de comparaciones: fuera del hilo de la pantalla y con un solo cambio de la cola.
     * Antes se movían una por una, y cada una volvía a leer la cola entera.
     */
    fun orderForMix() {
        viewModelScope.launch {
            val state = controller.state.value
            val current = state.current ?: return@launch
            val order = withContext(Dispatchers.Default) {
                val analyzed = features.all().associateBy { it.trackId }
                val upcoming = state.queue.drop(state.currentIndex + 1)
                MixOrder.order(analyzed[current.trackId], upcoming.map { it.key to analyzed[it.trackId] })
            }
            queue.arrange(order)
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
