package dev.angel.sonora.feature.video

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.VideoFeed
import dev.angel.sonora.core.domain.model.VideoPage
import dev.angel.sonora.core.domain.model.VideoPick
import dev.angel.sonora.core.domain.model.VideoResult
import dev.angel.sonora.core.domain.model.VideoTopic
import dev.angel.sonora.core.domain.model.WatchedVideo
import dev.angel.sonora.core.domain.repository.VideoHistory
import dev.angel.sonora.core.domain.repository.VideoSource
import dev.angel.sonora.core.domain.repository.VideoTopics
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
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

/** Lo que recomienda la pestaña Videos. */
data class VideoFeedState(
    /** Lo que se ha buscado, de lo más reciente a lo más viejo: los botones de arriba. */
    val searches: List<VideoTopic> = emptyList(),
    /** El botón tocado: solo sus videos. null = "Para ti". */
    val selected: VideoTopic? = null,
    val picks: List<VideoPick> = emptyList(),
    /** El último que se dejó a medias. */
    val resume: WatchedVideo? = null,
)

/** La pestaña Videos: buscar (página por página), lo que se recomienda según lo buscado y el historial. */
@HiltViewModel
class VideosViewModel @Inject constructor(
    private val source: VideoSource,
    private val history: VideoHistory,
    private val topics: VideoTopics,
) : ViewModel(screenScope()) {

    private val _state = MutableStateFlow(VideoSearchState())
    val state: StateFlow<VideoSearchState> = _state.asStateFlow()

    val watched: StateFlow<List<WatchedVideo>> =
        history.observe().keepTrying().stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    private val selectedKey = MutableStateFlow<String?>(null)

    /** Sube cada vez que se piden otros: cambia por dónde empieza cada tema. */
    private val turn = MutableStateFlow(0)

    /** null mientras se lee del teléfono. */
    val feed: StateFlow<VideoFeedState?> = combine(
        topics.observe(),
        history.observe().map { list -> list.take(SEEN) },
        selectedKey,
        turn,
        ::feedOf,
    ).flowOn(Dispatchers.Default).keepTrying().stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private fun feedOf(all: List<VideoTopic>, watched: List<WatchedVideo>, key: String?, turn: Int): VideoFeedState {
        val now = System.currentTimeMillis()
        val searches = all.filter { it.kind == VideoTopic.Kind.SEARCH }
        val selected = searches.firstOrNull { it.key == key }
        return VideoFeedState(
            searches = searches,
            selected = selected,
            // De una búsqueda, todo lo que salió y en su orden; en "Para ti", sin lo que ya se vio.
            picks = selected?.videos?.map { VideoPick(it, selected) }
                ?: VideoFeed.mix(all, watched.mapTo(HashSet()) { it.video.id }, now, turn),
            resume = watched.firstOrNull()?.takeIf { it.positionMs >= MIN_RESUME_MS && now - it.watchedAtMs < RESUME_DAYS_MS },
        )
    }

    fun select(topic: VideoTopic?) {
        selectedKey.value = topic?.key
    }

    private var lastAskedAtMs = 0L

    /**
     * Deslizar hacia abajo: otros videos. Se cambia el orden y, como mucho una vez por minuto, se le piden a YouTube más de una
     * de las búsquedas (cada vez de otra): si se le pregunta mucho deja de contestar por un rato.
     */
    fun refresh() {
        if (_refreshing.value) return
        _refreshing.value = true
        val state = feed.value
        val topic = state?.selected ?: state?.searches?.takeIf { it.isNotEmpty() }?.let { it[turn.value % it.size] }
        turn.update { it + 1 }
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            if (topic != null && now - lastAskedAtMs >= ASK_EVERY_MS) {
                lastAskedAtMs = now
                attempt {
                    val first = source.search(topic.label)
                    val more = if (first.next == null) emptyList() else source.more(first).items
                    topics.renew(topic, more + first.items)
                }
            } else {
                delay(QUICK_REFRESH_MS)
            }
            _refreshing.value = false
        }
    }

    fun forget(topic: VideoTopic) {
        viewModelScope.launch { topics.forget(topic) }
    }

    /** Olvida las búsquedas y las recomendaciones que salían de ellas. */
    fun clearSearches() {
        selectedKey.value = null
        viewModelScope.launch { topics.clear(VideoTopic.Kind.SEARCH) }
    }

    private var lastPage: VideoPage? = null
    private var searchJob: Job? = null

    /** Sin texto se vuelve a las recomendaciones. */
    fun setQuery(query: String) {
        if (query.isEmpty()) clearSearch() else _state.update { it.copy(query = query, searched = false) }
    }

    fun clearSearch() {
        searchJob?.cancel()
        lastPage = null
        _state.value = VideoSearchState()
    }

    fun search(query: String) {
        setQuery(query)
        search()
    }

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
            // Con esto se recomienda después; escrito bien, si YouTube lo corrigió.
            page?.let { topics.searched(it.corrected ?: query, it.items) }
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
        viewModelScope.launch {
            history.clear()
            topics.clear(VideoTopic.Kind.OPENED)
        }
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

        /** Los últimos vistos no se recomiendan otra vez. */
        const val SEEN = 100
        const val MIN_RESUME_MS = 5_000L
        const val RESUME_DAYS_MS = 7 * 86_400_000L
        const val ASK_EVERY_MS = 60_000L
        const val QUICK_REFRESH_MS = 350L
    }
}
