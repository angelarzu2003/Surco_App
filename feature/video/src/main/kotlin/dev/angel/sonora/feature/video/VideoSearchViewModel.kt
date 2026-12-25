package dev.angel.sonora.feature.video

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.VideoPage
import dev.angel.sonora.core.domain.model.VideoResult
import dev.angel.sonora.core.domain.model.WatchedVideo
import dev.angel.sonora.core.domain.repository.VideoHistory
import dev.angel.sonora.core.domain.repository.VideoSource
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class VideoSearchState(
    val query: String = "",
    val results: List<VideoResult> = emptyList(),
    val searching: Boolean = false,
    val searchFailed: Boolean = false,
    /** Ya terminó una búsqueda con este texto (para decir "sin resultados" en vez de la ayuda). */
    val searched: Boolean = false,
    /** Hay más resultados que pedir al llegar al final. */
    val hasMore: Boolean = false,
    val loadingMore: Boolean = false,
)

/** Buscar videos por nombre (página por página) y el historial "Seguir viendo". */
@HiltViewModel
class VideoSearchViewModel @Inject constructor(private val source: VideoSource, private val history: VideoHistory) :
    ViewModel(screenScope()) {

    private val _state = MutableStateFlow(VideoSearchState())
    val state: StateFlow<VideoSearchState> = _state.asStateFlow()

    val watched: StateFlow<List<WatchedVideo>> =
        history.observe().keepTrying().stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    private var lastPage: VideoPage? = null
    private var searchJob: Job? = null

    fun setQuery(query: String) = _state.update { it.copy(query = query, searched = false) }

    fun search() {
        val query = state.value.query.trim()
        if (query.isEmpty()) return
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            // Buscar cancela un "cargar más" a medias: sin quitar su marca, no volvía a cargar más nunca.
            _state.update {
                it.copy(searching = true, loadingMore = false, searchFailed = false, results = emptyList(), hasMore = false)
            }
            val page = attempt { source.search(query) }
            lastPage = page
            _state.update {
                it.copy(
                    searching = false,
                    results = page?.items.orEmpty().distinctBy { video -> video.id },
                    searchFailed = page == null,
                    searched = true,
                    hasMore = page?.next != null,
                )
            }
        }
    }

    /** Al llegar al final de la lista: la página siguiente (sin repetir videos que ya están). */
    fun loadMore() {
        val previous = lastPage ?: return
        if (previous.next == null || state.value.loadingMore || state.value.searching) return
        _state.update { it.copy(loadingMore = true) }
        searchJob = viewModelScope.launch {
            val page = attempt { source.more(previous) }
            if (page != null) lastPage = page
            _state.update { current ->
                current.copy(
                    loadingMore = false,
                    results = (current.results + page?.items.orEmpty()).distinctBy { it.id },
                    // Si falló (se fue la red un momento) sigue habiendo más: al volver a bajar se pide otra vez.
                    hasMore = page == null || page.next != null,
                )
            }
        }
    }

    fun removeFromHistory(id: String) {
        viewModelScope.launch { history.remove(id) }
    }

    fun clearHistory() {
        viewModelScope.launch { history.clear() }
    }

    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (
        // Sin conexión o YouTube cambió: la pantalla ofrece reintentar.
        @Suppress("TooGenericExceptionCaught") e: Exception,
    ) {
        Faults.note(ErrorCode.SEARCH_RESULTS, e)
        null
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
