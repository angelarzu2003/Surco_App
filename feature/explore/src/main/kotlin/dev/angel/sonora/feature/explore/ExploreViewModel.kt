package dev.angel.sonora.feature.explore

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.model.ExploreGenre
import dev.angel.sonora.core.domain.model.RemoteTrack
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
) : ViewModel() {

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
        // YouTube no tiene una API de tendencias por género; se explora con Audius y Jamendo.
        val browsable = sources.filter { it in BROWSABLE }
        _state.value = ExploreUiState(genre, sources, browsable.map { TrendingSection(it, SectionState.Loading) })
        loading?.cancel()
        loading = viewModelScope.launch {
            browsable.forEach { source ->
                launch {
                    val result = try {
                        SectionState.Ready(catalog.trending(source, genre))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (
                        @Suppress("TooGenericExceptionCaught") _: Exception,
                    ) {
                        SectionState.Failed
                    }
                    _state.update { current ->
                        current.copy(sections = current.sections.map { if (it.source == source) it.copy(state = result) else it })
                    }
                }
            }
        }
    }

    internal companion object {
        const val ARG_GENRE = "genre"
        val BROWSABLE = setOf(TrackSource.AUDIUS, TrackSource.JAMENDO)
    }
}
