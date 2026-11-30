package dev.angel.sonora.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.SongNames
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.TrackEditor
import dev.angel.sonora.core.domain.streaming.OnlineCatalog
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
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
    private val catalog: OnlineCatalog,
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

    /** El mejor resultado de YouTube cuyo título y artista están en el nombre del archivo; null si ninguno convence. */
    private suspend fun propose(track: Track): NameProposal? {
        val query = SongNames.searchQuery(track.artist, track.title).takeIf { it.isNotBlank() } ?: return null
        // Sin red o si YouTube falla, esa se salta (las demás siguen).
        val results = runCatching { catalog.search(query) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull()?.bySource?.get(TrackSource.YOUTUBE).orEmpty().take(RESULTS)
        val wanted = SongNames.words(query).toSet()
        val best = results.flatMap(::forms)
            .mapNotNull { (artist, title) -> match(wanted, artist, title)?.let { Triple(artist, title, it) } }
            .maxByOrNull { it.third } ?: return null
        val (artist, title) = best
        val same = title.equals(track.title.trim(), ignoreCase = true) && artist.equals(track.artist.trim(), ignoreCase = true)
        return if (same) null else NameProposal(track, title, artist)
    }

    /** Las formas limpias de un resultado ("Ed Sheeran - Shape of You (Official Video)" → Ed Sheeran / Shape of You). */
    private fun forms(result: RemoteTrack): List<Pair<String, String>> = SongNames.variants(result.artist, result.title)
        .map { (artist, title) -> SongNames.cleanArtist(artist) to SongNames.cleanTitle(title) }

    /**
     * Qué tanto coincide: casi todas las palabras del título y la mitad de las del artista tienen que estar en el nombre
     * del archivo (así "Shape of You" de Ed Sheeran sí, y un cover de otro canal no). Null si no alcanza.
     */
    private fun match(wanted: Set<String>, artist: String, title: String): Float? {
        val titleWords = SongNames.words(title)
        val artistWords = SongNames.words(artist)
        if (titleWords.isEmpty() || artistWords.isEmpty()) return null
        val titleHit = titleWords.count { it in wanted }.toFloat() / titleWords.size
        val artistHit = artistWords.count { it in wanted }.toFloat() / artistWords.size
        return (titleHit + artistHit).takeIf { titleHit >= TITLE_MATCH && artistHit >= ARTIST_MATCH }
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
        const val RESULTS = 6
        const val TITLE_MATCH = 0.75f
        const val ARTIST_MATCH = 0.5f
    }
}
