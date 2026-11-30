package dev.angel.sonora.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.model.SongNames
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.recommendation.SongIdentities
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.TrackEditor
import javax.inject.Inject
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Un nombre corregido que se propone: el de ahora y el que se encontró en internet. */
data class NameProposal(val track: Track, val title: String, val artist: String, val selected: Boolean = true)

data class NameCleanupState(
    /** Canciones con nombre sucio que se revisan y cuántas van. */
    val total: Int = 0,
    val checked: Int = 0,
    val proposals: List<NameProposal> = emptyList(),
    val searching: Boolean = true,
    val applied: Int? = null,
)

/**
 * "Limpiar nombres de canciones" (pedido del dueño, 29/11): las canciones del teléfono con nombres como
 * "ed_sheeran_shape_on_you_(vmuzice.com)_1" se buscan en internet por su nombre limpio y se propone el de verdad
 * ("Shape of You · Ed Sheeran"). Lo que se acepta se guarda en Surco (como "Editar datos"): no toca los archivos ni pide
 * permisos, y la IA las reconoce mejor.
 */
@HiltViewModel
class NameCleanupViewModel @Inject constructor(
    private val library: LibraryRepository,
    private val identities: SongIdentities,
    private val editor: TrackEditor,
) : ViewModel() {

    private val _state = MutableStateFlow(NameCleanupState())
    val state: StateFlow<NameCleanupState> = _state.asStateFlow()

    init {
        viewModelScope.launch { search() }
    }

    private suspend fun search() {
        val messy = library.observeTracks(TrackFilter.All).first()
            .filter { !it.isRemote && SongNames.isMessy(it.artist, it.title) }
            .take(MAX_TRACKS)
        _state.value = NameCleanupState(total = messy.size, searching = messy.isNotEmpty())
        messy.chunked(PARALLEL).forEach { group ->
            val found = coroutineScope { group.map { track -> async { propose(track) } }.awaitAll() }.filterNotNull()
            _state.update { it.copy(checked = it.checked + group.size, proposals = it.proposals + found) }
        }
        _state.update { it.copy(searching = false) }
    }

    /** El nombre real de la canción (buscado en internet y confirmado); null si no se encontró uno seguro. */
    private suspend fun propose(track: Track): NameProposal? {
        val found = identities.identify(track) ?: return null
        val same = found.title.equals(track.title.trim(), ignoreCase = true) && found.artist.equals(track.artist.trim(), ignoreCase = true)
        return if (same) null else NameProposal(track, found.title, found.artist)
    }

    fun toggle(id: TrackId) = _state.update { state ->
        state.copy(proposals = state.proposals.map { if (it.track.id == id) it.copy(selected = !it.selected) else it })
    }

    fun apply() {
        val chosen = state.value.proposals.filter { it.selected }
        viewModelScope.launch {
            chosen.forEach { editor.rename(it.track, it.title, it.artist, it.track.album) }
            _state.update { it.copy(applied = chosen.size, proposals = it.proposals - chosen.toSet()) }
        }
    }

    private companion object {
        /** Como mucho, para no pasar minutos buscando (cada una es una búsqueda en YouTube). */
        const val MAX_TRACKS = 300
        const val PARALLEL = 4
    }
}
