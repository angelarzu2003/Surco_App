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
import dev.angel.sonora.core.domain.streaming.StreamResolver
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
    private val resolver: StreamResolver,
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
            // Cada fuente aparece en cuanto responde; "cargando" sigue hasta que contesta la última.
            var last = OnlineSearchResults(text, emptyMap())
            try {
                catalog.searchProgressive(trimmed).collect { partial ->
                    last = partial.copy(query = text)
                    emit(OnlineState(query = text, loading = true, results = last))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") _: Exception,
            ) {
                // Se queda con lo que alcanzó a llegar.
            }
            prefetchTop(last)
            emit(OnlineState(query = text, results = last, hasSources = last.bySource.isNotEmpty() || last.failed.isNotEmpty()))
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

    /**
     * Las primeras canciones en línea se resuelven por adelantado (URL lista en caché): al tocarlas, el
     * reproductor ya no espera a la cadena de planes y empieza a sonar casi al instante.
     */
    private fun prefetchTop(results: OnlineSearchResults) {
        val top = results.bySource.values.firstOrNull().orEmpty().take(PREFETCH_TOP).map { it.source to it.sourceId }
        if (top.isEmpty()) return
        viewModelScope.launch {
            try {
                resolver.prefetch(top)
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") _: Exception,
            ) {
                // Solo era una ayuda: al tocarla se resuelve como siempre.
            }
        }
    }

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
        const val DEBOUNCE_MS = 80L
        const val ONLINE_DEBOUNCE_MS = 280L
        const val PREFETCH_TOP = 2
        const val MIN_ONLINE_QUERY = 2
        const val SUGGEST_DEBOUNCE_MS = 120L
        const val MAX_PAST_SUGGESTIONS = 3
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
