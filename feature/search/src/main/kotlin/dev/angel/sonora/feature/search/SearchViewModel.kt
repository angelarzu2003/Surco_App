package dev.angel.sonora.feature.search

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.model.OnlineSearchResults
import dev.angel.sonora.core.domain.model.SearchResults
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.SearchHistoryRepository
import dev.angel.sonora.core.domain.streaming.OnlineCatalog
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch

enum class SearchFilter { ALL, SONGS, ALBUMS, ARTISTS, PLAYLISTS, ONLINE }

/** Búsqueda en línea: [loading] mientras responden los catálogos; [hasSources] false si no hay ninguno activo. */
data class OnlineState(
    val query: String = "",
    val loading: Boolean = false,
    val results: OnlineSearchResults = OnlineSearchResults.empty(),
    val hasSources: Boolean = true,
)

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    library: LibraryRepository,
    catalog: OnlineCatalog,
    private val history: SearchHistoryRepository,
) : ViewModel() {

    val query: StateFlow<String> = savedState.getStateFlow(KEY_QUERY, "")
    val filter: StateFlow<SearchFilter> = savedState.getStateFlow(KEY_FILTER, SearchFilter.ALL)

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    val results: StateFlow<SearchResults> = query
        .debounce(DEBOUNCE_MS)
        .mapLatest { library.search(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), SearchResults.empty())

    /** Cada "Reintentar" vuelve a preguntar a los catálogos con el mismo texto. */
    private val onlineRetries = MutableStateFlow(0)

    /** Más espera que la local: cada letra no debe ser una petición a cada catálogo. */
    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    val online: StateFlow<OnlineState> = combine(query.debounce(ONLINE_DEBOUNCE_MS), onlineRetries) { text, _ -> text }
        .transformLatest { text ->
            val trimmed = text.trim()
            if (trimmed.length < MIN_ONLINE_QUERY) {
                emit(OnlineState(query = text))
                return@transformLatest
            }
            emit(OnlineState(query = text, loading = true))
            val found = try {
                catalog.search(trimmed)
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") _: Exception,
            ) {
                OnlineSearchResults(text, emptyMap())
            }
            emit(OnlineState(query = text, results = found, hasSources = found.bySource.isNotEmpty() || found.failed.isNotEmpty()))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), OnlineState())

    /** Búsquedas recientes (se muestran con el campo vacío). */
    val recent: StateFlow<List<String>> = history.recentSearches
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    /** Al escribir: primero lo que ya buscaste que empieza igual y luego lo que sugiere YouTube Music. */
    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    val suggestions: StateFlow<List<String>> = query
        .debounce(SUGGEST_DEBOUNCE_MS)
        .transformLatest { text ->
            val trimmed = text.trim()
            if (trimmed.isEmpty()) {
                emit(emptyList())
                return@transformLatest
            }
            val past = recent.value.filter { it.startsWith(trimmed, ignoreCase = true) && !it.equals(trimmed, ignoreCase = true) }
            emit(past.take(MAX_PAST_SUGGESTIONS))
            val online = try {
                catalog.suggestions(trimmed)
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") _: Exception,
            ) {
                emptyList()
            }
            emit(
                (past.take(MAX_PAST_SUGGESTIONS) + online).distinctBy {
                    it.lowercase()
                }.filterNot { it.equals(trimmed, ignoreCase = true) },
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    fun retryOnline() {
        onlineRetries.value++
    }

    fun onQueryChange(value: String) {
        savedState[KEY_QUERY] = value
    }

    /** Se guarda la búsqueda al confirmarla (teclado) o al usar uno de sus resultados. */
    fun remember(value: String = query.value) {
        viewModelScope.launch { history.addSearch(value) }
    }

    fun useSuggestion(value: String) {
        onQueryChange(value)
        remember(value)
    }

    fun forget(value: String) {
        viewModelScope.launch { history.removeSearch(value) }
    }

    fun clearRecent() {
        viewModelScope.launch { history.clearSearches() }
    }

    fun onFilterChange(value: SearchFilter) {
        savedState[KEY_FILTER] = value
    }

    private companion object {
        const val KEY_QUERY = "query"
        const val KEY_FILTER = "filter"
        const val DEBOUNCE_MS = 150L
        const val ONLINE_DEBOUNCE_MS = 500L
        const val MIN_ONLINE_QUERY = 2
        const val SUGGEST_DEBOUNCE_MS = 250L
        const val MAX_PAST_SUGGESTIONS = 3
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
