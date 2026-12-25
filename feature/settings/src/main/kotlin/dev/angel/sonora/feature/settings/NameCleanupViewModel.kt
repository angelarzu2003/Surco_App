package dev.angel.sonora.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.SongNames
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.recommendation.SongIdentities
import dev.angel.sonora.core.domain.recommendation.SongIdentity
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.TrackEditor
import javax.inject.Inject
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Un nombre corregido que se propone: el de ahora y el que se encontró en internet. */
data class NameProposal(
    val track: Track,
    val title: String,
    val artist: String,
    val selected: Boolean = true,
    val album: String = track.album,
)

data class NameCleanupState(
    /** Canciones con nombre sucio que se revisan y cuántas van. */
    val total: Int = 0,
    val checked: Int = 0,
    val proposals: List<NameProposal> = emptyList(),
    /** Con nombre real confirmado (cambie o no) y las que no se pudieron identificar. */
    val identified: Int = 0,
    val notFound: List<Track> = emptyList(),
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
) : ViewModel(screenScope()) {

    private val _state = MutableStateFlow(NameCleanupState())
    val state: StateFlow<NameCleanupState> = _state.asStateFlow()

    init {
        viewModelScope.launch { search() }
    }

    private suspend fun search() {
        // Todas las del teléfono (las de nombre sucio primero): también se confirma el nombre de las que ya están bien.
        val local = library.observeTracks(TrackFilter.All).first()
            .filter { !it.isRemote }
            .sortedByDescending { SongNames.isMessy(it.artist, it.title) }
            .take(MAX_TRACKS)
        _state.value = NameCleanupState(total = local.size, searching = local.isNotEmpty())
        local.chunked(PARALLEL).forEach { group ->
            val results = coroutineScope { group.map { track -> async { track to identities.identify(track) } }.awaitAll() }
            val proposals = results.mapNotNull { (track, found) -> found?.let { proposal(track, it) } }
            val missing = results.filter { it.second == null }.map { it.first }
            _state.update {
                it.copy(
                    checked = it.checked + group.size,
                    identified = it.identified + (results.size - missing.size),
                    proposals = it.proposals + proposals,
                    notFound = it.notFound + missing,
                )
            }
        }
        _state.update { it.copy(searching = false) }
    }

    /** Se propone solo si el nombre real es distinto del que tiene. */
    private fun proposal(track: Track, found: SongIdentity): NameProposal? {
        val same = found.title.equals(track.title.trim(), ignoreCase = true) && found.artist.equals(track.artist.trim(), ignoreCase = true)
        return if (same) null else NameProposal(track, found.title, found.artist)
    }

    fun toggle(id: TrackId) = _state.update { state ->
        state.copy(proposals = state.proposals.map { if (it.track.id == id) it.copy(selected = !it.selected) else it })
    }

    fun apply() {
        val chosen = state.value.proposals.filter { it.selected }
        viewModelScope.launch {
            // Las elegidas cambian todas aunque salgas de la pantalla.
            withContext(NonCancellable) { chosen.forEach { editor.rename(it.track, it.title, it.artist, it.track.album) } }
            _state.update { it.copy(applied = chosen.size, proposals = it.proposals - chosen.toSet()) }
        }
    }

    private companion object {
        /** Como mucho, para no pasar minutos buscando (cada una es una búsqueda en YouTube). */
        const val MAX_TRACKS = 1_000
        const val PARALLEL = 3
    }
}
