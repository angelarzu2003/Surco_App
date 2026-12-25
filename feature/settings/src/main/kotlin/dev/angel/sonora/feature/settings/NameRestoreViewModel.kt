package dev.angel.sonora.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.recommendation.SongIdentities
import dev.angel.sonora.core.domain.repository.OriginalNames
import dev.angel.sonora.core.domain.repository.TrackEditor
import javax.inject.Inject
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class NameRestoreState(
    val loading: Boolean = true,
    val proposals: List<NameProposal> = emptyList(),
    val restoring: Boolean = false,
    val restored: Int? = null,
)

/**
 * "Restaurar nombres originales" (pedido del dueño, 2/12): las canciones cuyo nombre cambió en Surco vuelven al de su
 * archivo. Vienen marcadas las que cambió "Limpiar nombres"; las demás (a mano o por "Buscar carátulas"), sin marcar.
 */
@HiltViewModel
class NameRestoreViewModel @Inject constructor(
    private val names: OriginalNames,
    private val identities: SongIdentities,
    private val editor: TrackEditor,
) : ViewModel(screenScope()) {

    private val _state = MutableStateFlow(NameRestoreState())
    val state: StateFlow<NameRestoreState> = _state.asStateFlow()

    /** Cada vez que se abre: los nombres pudieron cambiar desde la última. */
    fun load() {
        if (state.value.restoring) return
        _state.value = NameRestoreState()
        viewModelScope.launch {
            val found = names.renamed()
                .map { NameProposal(it.track, it.title, it.artist, identities.renamedByCleanup(it.track), it.album) }
                .sortedByDescending { it.selected }
            _state.value = NameRestoreState(loading = false, proposals = found)
        }
    }

    fun toggle(id: TrackId) = _state.update { state ->
        state.copy(proposals = state.proposals.map { if (it.track.id == id) it.copy(selected = !it.selected) else it })
    }

    fun selectAll(selected: Boolean) = _state.update { state ->
        state.copy(proposals = state.proposals.map { it.copy(selected = selected) })
    }

    fun restore() {
        val chosen = state.value.proposals.filter { it.selected }
        if (chosen.isEmpty() || state.value.restoring) return
        _state.update { it.copy(restoring = true) }
        viewModelScope.launch {
            // Las elegidas cambian todas aunque salgas de la pantalla.
            withContext(NonCancellable) { chosen.forEach { editor.rename(it.track, it.title, it.artist, it.album) } }
            val done = chosen.mapTo(HashSet()) { it.track.id }
            _state.update { state ->
                state.copy(restoring = false, restored = done.size, proposals = state.proposals.filterNot { it.track.id in done })
            }
        }
    }
}
