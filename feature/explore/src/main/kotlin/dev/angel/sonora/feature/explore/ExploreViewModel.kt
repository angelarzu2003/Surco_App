package dev.angel.sonora.feature.explore

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.ExploreGenre
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.SongFilter
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.OnlineCatalog
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface SectionState {
    data object Loading : SectionState
    data class Ready(val tracks: List<RemoteTrack>) : SectionState
    data object Failed : SectionState
}

data class TrendingSection(val source: TrackSource, val state: SectionState)

/** [sources] es null mientras se leen los ajustes; vacío si no hay ninguna fuente en línea activa. */
data class ExploreUiState(
    val genre: ExploreGenre? = null,
    val sources: Set<TrackSource>? = null,
    val sections: List<TrendingSection> = emptyList(),
    val offline: Boolean = false,
)

/** Explorar y la pantalla de un género comparten lógica: tendencias por fuente, con o sin filtro de género. */
@HiltViewModel
class ExploreViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val catalog: OnlineCatalog,
    private val network: NetworkStatus,
) : ViewModel(screenScope()) {

    private val genre: ExploreGenre? = savedState.get<String>(ARG_GENRE)?.let { name ->
        ExploreGenre.entries.firstOrNull { it.name == name }
    }
    private val _state = MutableStateFlow(ExploreUiState(genre = genre))
    val state: StateFlow<ExploreUiState> = _state.asStateFlow()
    private var loading: Job? = null

    init {
        viewModelScope.launch {
            // Al volver la red se recarga sola.
            combine(catalog.availableSources, network.canStream) { sources, online -> sources to online }
                .distinctUntilChanged()
                .collect { (sources, online) -> if (online) load(sources) else showOffline(sources) }
        }
    }

    fun retry() {
        _state.value.sources?.let(::load)
    }

    private fun showOffline(sources: Set<TrackSource>) {
        loading?.cancel()
        _state.value = ExploreUiState(genre, sources, offline = true)
    }

    private fun load(sources: Set<TrackSource>) {
        // En un género, primero lo popular de YouTube ("rock hits"): las tendencias de Audius y Jamendo son de artistas
        // independientes que etiquetan a su gusto (en Rock salía anime y japonés, 28/11). YouTube no tiene tendencias por
        // género: se busca.
        val youtube = listOfNotNull(TrackSource.YOUTUBE.takeIf { genre != null && it in sources })
        val browsable = youtube + sources.filter { it in BROWSABLE }
        _state.value = ExploreUiState(genre, sources, browsable.map { TrendingSection(it, SectionState.Loading) })
        loading?.cancel()
        loading = viewModelScope.launch {
            browsable.forEach { source ->
                launch {
                    val result = try {
                        val tracks = if (source == TrackSource.YOUTUBE) popular() else catalog.trending(source, genre)
                        // La lista usa el id de clave: uno repetido cerraría la app.
                        SectionState.Ready(withoutMixes(tracks).distinctBy { it.sourceId })
                    } catch (e: CancellationException) {
                        throw e
                    } catch (
                        @Suppress("TooGenericExceptionCaught") e: Exception,
                    ) {
                        Faults.note(ErrorCode.RECO_EXPLORE, e)
                        SectionState.Failed
                    }
                    _state.update { current ->
                        current.copy(sections = current.sections.map { if (it.source == source) it.copy(state = result) else it })
                    }
                }
            }
        }
    }

    /**
     * Sin las mezclas de 1 o 2 horas que salían en Pop entre las canciones. En clásica las obras son largas de por sí. Si
     * solo hay mezclas (Lo-fi), se quedan: peor es una sección vacía.
     */
    private fun withoutMixes(tracks: List<RemoteTrack>): List<RemoteTrack> {
        val longest = if (genre in LONG_WORKS) LONG_WORK_MS else SongFilter.MAX_SONG_MS
        return tracks.filterNot { SongFilter.isLongMix(it.title, it.durationMs, longest) }.ifEmpty { tracks }
    }

    /** Las canciones más conocidas del género en YouTube Music. */
    private suspend fun popular(): List<RemoteTrack> {
        val query = genre?.let(GENRE_QUERY::get) ?: return emptyList()
        return SongFilter.remoteSongs(catalog.searchOnly(TrackSource.YOUTUBE, query))
    }

    internal companion object {
        const val ARG_GENRE = "genre"

        /** Una sinfonía o una pieza ambiental pueden durar esto sin ser una mezcla. */
        private const val LONG_WORK_MS = 45 * 60_000L
        private val LONG_WORKS = setOf(ExploreGenre.CLASSICAL, ExploreGenre.AMBIENT)

        /** Lo que se busca en YouTube por género (lo mismo que usa el recomendador). */
        private val GENRE_QUERY = mapOf(
            ExploreGenre.ELECTRONIC to "electronic hits",
            ExploreGenre.HIP_HOP to "hip hop hits",
            ExploreGenre.LOFI to "lofi beats",
            ExploreGenre.POP to "pop hits",
            ExploreGenre.ROCK to "rock hits",
            ExploreGenre.JAZZ to "jazz classics",
            ExploreGenre.CLASSICAL to "classical masterpieces",
            ExploreGenre.AMBIENT to "ambient music",
            ExploreGenre.LATIN to "musica latina exitos",
            ExploreGenre.RNB to "r&b soul hits",
            ExploreGenre.CHILL to "chill vibes",
            ExploreGenre.WORKOUT to "workout music",
        )
        val BROWSABLE = setOf(TrackSource.AUDIUS, TrackSource.JAMENDO)
    }
}
