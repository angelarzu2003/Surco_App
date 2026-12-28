package dev.angel.sonora.feature.search

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.OnlineSearchResults
import dev.angel.sonora.core.domain.model.SearchResults
import dev.angel.sonora.core.domain.model.SongFilter
import dev.angel.sonora.core.domain.model.SpellFix
import dev.angel.sonora.core.domain.model.Spelling
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.SearchHistoryRepository
import dev.angel.sonora.core.domain.streaming.AudioPreloader
import dev.angel.sonora.core.domain.streaming.OnlineAlbum
import dev.angel.sonora.core.domain.streaming.OnlineArtist
import dev.angel.sonora.core.domain.streaming.OnlineBrowser
import dev.angel.sonora.core.domain.streaming.OnlineCatalog
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

enum class SearchFilter { ALL, SONGS, ALBUMS, ARTISTS, PLAYLISTS, ONLINE }

/**
 * Búsqueda en línea: [loading] mientras responden los catálogos; [hasSources] false si no hay ninguno activo. [albums] y
 * [artists] son de YouTube Music (vacíos si falló o está apagado: las canciones siguen).
 */
data class OnlineState(
    val query: String = "",
    /** Lo que se buscó de verdad: [query], o cómo se escribe si tenía un error. */
    val searched: String = query,
    val loading: Boolean = false,
    val results: OnlineSearchResults = OnlineSearchResults.empty(),
    val hasSources: Boolean = true,
    val albums: List<OnlineAlbum> = emptyList(),
    val artists: List<OnlineArtist> = emptyList(),
    /** Todavía se buscan los álbumes y artistas (llegan aparte de las canciones). */
    val browserLoading: Boolean = false,
    /** Los álbumes o los artistas no se pudieron pedir: no es lo mismo que "no hay". */
    val browserFailed: Boolean = false,
)

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val library: LibraryRepository,
    catalog: OnlineCatalog,
    browser: OnlineBrowser,
    private val history: SearchHistoryRepository,
    private val preloader: AudioPreloader,
) : ViewModel(screenScope()) {

    val query: StateFlow<String> = savedState.getStateFlow(KEY_QUERY, "")
    val filter: StateFlow<SearchFilter> = savedState.getStateFlow(KEY_FILTER, SearchFilter.ALL)

    /** Lo que se pidió buscar tal como está escrito. */
    private val asTyped = MutableStateFlow<String?>(null)

    /** Búsquedas recientes (se muestran con el campo vacío). */
    val recent: StateFlow<List<String>> = history.recentSearches
        .keepTrying()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    /** Al escribir: primero lo que ya buscaste que empieza igual y luego lo que sugiere YouTube Music. */
    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    private val suggested: StateFlow<Suggested> = query
        .debounce(SUGGEST_DEBOUNCE_MS)
        .transformLatest { text ->
            val trimmed = text.trim()
            if (trimmed.isEmpty()) {
                emit(Suggested(text))
                return@transformLatest
            }
            val past = recent.value.filter { it.startsWith(trimmed, ignoreCase = true) && !it.equals(trimmed, ignoreCase = true) }
                .take(MAX_PAST_SUGGESTIONS)
            emit(Suggested(text, past))
            val online = try {
                catalog.suggestions(trimmed)
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                Faults.note(ErrorCode.SEARCH_SUGGESTIONS, e)
                emptyList()
            }
            emit(Suggested(text, past, online))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), Suggested())

    val suggestions: StateFlow<List<String>> = suggested
        .map { found ->
            (found.past + found.online.orEmpty()).distinctBy { it.lowercase() }
                .filterNot { it.equals(found.text.trim(), ignoreCase = true) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    val results: StateFlow<SearchResults> = combine(query.debounce(DEBOUNCE_MS), asTyped, ::Pair)
        .transformLatest { (text, _) ->
            val exact = library.search(text).withoutShortAudio()
            emit(exact)
            if (!exact.isEmpty || text.trim().length < MIN_FIXED) return@transformLatest
            // Nada con lo escrito: puede tener un error.
            val similar = when (val spelling = spellingOf(text)) {
                is Spelling.Fixed -> library.search(spelling.text).takeIf { !it.isEmpty }?.copy(query = text, similarTo = spelling.text)
                    ?: library.searchSimilar(text, strict = false)

                Spelling.Right -> library.searchSimilar(text, strict = true)

                Spelling.Unknown -> library.searchSimilar(text, strict = false)
            }.withoutShortAudio()
            if (!similar.isEmpty) emit(similar)
        }
        .keepTrying()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), SearchResults.empty())

    /** Se tocó "Buscar «shakria»": eso se busca tal cual, sin corregirlo. */
    fun searchAsTyped() {
        asTyped.value = query.value.trim()
    }

    /**
     * Si [text] tiene un error de escritura, según lo que YouTube Music sugiere (ya se le pregunta al escribir). Cuando no
     * sugiere nada ("tigten up"), corrigen las palabras de tu música, si se parecen mucho.
     */
    private suspend fun spellingOf(text: String): Spelling {
        if (asTyped.value == text.trim()) return Spelling.Right
        val answer = withTimeoutOrNull(SPELLING_WAIT_MS) { suggested.first { it.text == text && it.online != null } }
        val spelling = SpellFix.fromSuggestions(text, answer?.online.orEmpty())
        if (spelling != Spelling.Unknown) return spelling
        val mine: String? = library.searchSimilar(text, strict = true).similarTo
        return if (mine == null) spelling else Spelling.Fixed(mine)
    }

    /** Cada "Reintentar" vuelve a preguntar a los catálogos con el mismo texto. */
    private val onlineRetries = MutableStateFlow(0)

    /**
     * Lo último que se terminó de buscar. Al volver de un álbum o de un artista se ve enseguida, mientras se busca otra vez
     * (casi siempre sale de lo que se recuerda): antes la lista se vaciaba, decía "cargando" y perdía por dónde iba.
     */
    private var answered: OnlineState? = null

    /**
     * Más espera que la local: cada letra no debe ser una petición a cada catálogo. Los álbumes y artistas llegan por su
     * lado: antes esperaban a que contestara (o se rindiera) la fuente de canciones más lenta.
     */
    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    val online: StateFlow<OnlineState> = combine(query.debounce(ONLINE_DEBOUNCE_MS), onlineRetries, asTyped) { text, _, _ -> text }
        .flatMapLatest { text ->
            val trimmed = text.trim()
            if (trimmed.length < MIN_ONLINE_QUERY) {
                flowOf(OnlineState(query = text))
            } else {
                val before = answered?.takeIf { it.query == text }
                // Con un error de escritura se busca otra vez, ya corregido: "shakria" traía covers y nombres raros.
                val terms = flow {
                    emit(trimmed)
                    (spellingOf(text) as? Spelling.Fixed)?.let { emit(it.text) }
                }
                val fresh = terms.flatMapLatest { term ->
                    combine(onlineSongs(catalog, text, term), browse(browser, trimmed, term)) { songs, found ->
                        songs.copy(
                            loading = songs.loading || found == null,
                            albums = found?.albums.orEmpty(),
                            artists = found?.artists.orEmpty(),
                            browserLoading = found == null,
                            browserFailed = found != null && (found.albums == null || found.artists == null),
                        )
                    }
                }.onEach { if (!it.loading) answered = it }
                if (before == null) fresh else fresh.filterNot { it.loading }.onStart { emit(before) }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), OnlineState())

    /** Las canciones: cada fuente aparece en cuanto responde; "cargando" sigue hasta que contesta la última. */
    private fun onlineSongs(catalog: OnlineCatalog, text: String, term: String): Flow<OnlineState> = flow {
        emit(OnlineState(query = text, searched = term, loading = true))
        coroutineScope {
            var last = OnlineSearchResults(text, emptyMap())
            val preloadedSources = HashSet<TrackSource>()
            try {
                catalog.searchProgressive(term).collect { partial ->
                    last =
                        partial.copy(query = text, bySource = partial.bySource.mapValues { (_, tracks) -> SongFilter.remoteSongs(tracks) })
                    emit(OnlineState(query = text, searched = term, loading = true, results = last))
                    // La fuente que va arriba recibe la precarga en cuanto aparece, sin esperar a la más lenta. Si después
                    // llega otra con mejores resultados (YouTube suele contestar después de Audius) y pasa arriba, también la
                    // suya: es la que se toca. Va dentro de este bloque: si se escribe otra cosa, se cancela con la búsqueda.
                    val leader = leadingSongs(last)
                    if (leader != null && leader.first !in preloadedSources && preloadedSources.size < MAX_PRELOADED_SOURCES) {
                        preloadedSources += leader.first
                        launch { prefetch(leader.second) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                // Se queda con lo que alcanzó a llegar.
                Faults.note(ErrorCode.SEARCH_RESULTS, e)
            }
            val hasSources = last.bySource.isNotEmpty() || last.failed.isNotEmpty()
            emit(OnlineState(query = text, searched = term, results = last, hasSources = hasSources))
        }
    }

    /** Lo que dio YouTube Music; null en lo que no contestó. */
    private class Found(val albums: List<OnlineAlbum>?, val artists: List<OnlineArtist>?)

    /**
     * Busca [term]: lo que se escribió ([trimmed]) o su corrección. null mientras se busca. Espera un poco más que las canciones:
     * son dos preguntas más, y casi siempre se sigue escribiendo.
     */
    private fun browse(browser: OnlineBrowser, trimmed: String, term: String): Flow<Found?> = flow {
        emit(null)
        delay(BROWSE_DELAY_MS)
        // Ya se escribió otra cosa: su búsqueda está por empezar y cancela esta.
        if (query.value.trim() != trimmed) awaitCancellation()
        emit(
            coroutineScope {
                val albums = async { orNull { browser.albums(term) } }
                val artists = async { orNull { browser.artists(term) } }
                Found(albums.await(), artists.await())
            },
        )
    }

    /**
     * La fuente que va arriba (las fuentes llegan ordenadas por su mejor resultado) y sus primeras canciones: lo que más
     * probablemente se toque. null si ninguna trajo canciones.
     */
    private fun leadingSongs(results: OnlineSearchResults): Pair<TrackSource, List<Pair<TrackSource, String>>>? =
        results.bySource.entries.firstOrNull { it.value.isNotEmpty() }?.let { (source, tracks) ->
            source to tracks.take(PREFETCH_TOP).map { it.source to it.sourceId }
        }

    /**
     * Las primeras canciones en línea se resuelven por adelantado (URL lista en caché): al tocarlas, el
     * reproductor ya no espera a la cadena de planes y empieza a sonar casi al instante.
     */
    private suspend fun prefetch(items: List<Pair<TrackSource, String>>) {
        try {
            preloader.preload(items)
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            // Solo era una ayuda: al tocarla se resuelve como siempre.
            Faults.note(ErrorCode.PLAY_PREPARE_NEXT, e)
        }
    }

    fun retryOnline() {
        // Que se vea que lo está intentando.
        answered = null
        onlineRetries.value++
    }

    fun onQueryChange(value: String) {
        savedState[KEY_QUERY] = value.take(MAX_QUERY)
    }

    /** Se guarda la búsqueda al confirmarla (teclado) o al usar uno de sus resultados; ya corregida, si tenía un error. */
    fun remember(value: String = online.value.takeIf { it.query == query.value }?.searched ?: query.value) {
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

    /** Sin notas de voz, tonos ni avances: solo canciones (también debajo de cada lista). */
    private fun SearchResults.withoutShortAudio() = copy(
        tracks = SongFilter.songs(tracks),
        playlistHits = playlistHits.mapNotNull { hit ->
            SongFilter.songs(hit.tracks).takeIf { it.isNotEmpty() }?.let { hit.copy(tracks = it) }
        },
    )

    private suspend fun <T> orNull(block: suspend () -> List<T>): List<T>? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (
        @Suppress("TooGenericExceptionCaught") e: Exception,
    ) {
        Faults.note(ErrorCode.SEARCH_RESULTS, e)
        null
    }

    /** Lo que se sugiere para [text]: lo que ya se buscó y lo de YouTube Music ([online], null mientras no contesta). */
    private data class Suggested(val text: String = "", val past: List<String> = emptyList(), val online: List<String>? = null)

    private companion object {
        const val KEY_QUERY = QUERY_ARG
        const val KEY_FILTER = "filter"
        const val DEBOUNCE_MS = 80L
        const val ONLINE_DEBOUNCE_MS = 280L

        /** Además de [ONLINE_DEBOUNCE_MS]. */
        const val BROWSE_DELAY_MS = 420L
        const val PREFETCH_TOP = 3

        /** Como mucho la primera fuente que contesta y la que quede arriba al final: pocos datos aunque cambie el orden. */
        const val MAX_PRELOADED_SOURCES = 2
        const val MIN_ONLINE_QUERY = 2

        /** Pegar la letra entera de una canción no es una búsqueda: ningún servicio la acepta. */
        const val MAX_QUERY = 300
        const val SUGGEST_DEBOUNCE_MS = 120L
        const val MAX_PAST_SUGGESTIONS = 3
        const val STOP_TIMEOUT_MS = 5_000L

        /** Con menos letras casi cualquier palabra se parece a otra. */
        const val MIN_FIXED = 3

        /** Cuánto se esperan las sugerencias para saber si está bien escrito. */
        const val SPELLING_WAIT_MS = 2_000L
    }
}
