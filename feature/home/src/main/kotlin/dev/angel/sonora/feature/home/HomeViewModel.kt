package dev.angel.sonora.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.config.LibraryConfig
import dev.angel.sonora.core.domain.model.HomeRecommendations
import dev.angel.sonora.core.domain.model.Mix
import dev.angel.sonora.core.domain.model.MixKind
import dev.angel.sonora.core.domain.model.Mood
import dev.angel.sonora.core.domain.model.Playlist
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.ScanState
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.recommendation.Recommender
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.LibraryScanner
import dev.angel.sonora.core.domain.repository.PlaylistRepository
import dev.angel.sonora.core.domain.repository.QuickAccessRepository
import dev.angel.sonora.core.domain.streaming.AudioPreloader
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class HomeUiState(
    val loading: Boolean = true,
    val trackCount: Int = 0,
    val quickPicks: List<Track> = emptyList(),
    val listenAgain: List<Track> = emptyList(),
    val recentlyAdded: List<Track> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val scanning: Boolean = false,
    val recommendations: HomeRecommendations = HomeRecommendations(),
    val mood: MoodState? = null,
) {
    /** Sin canciones en el teléfono pero con recomendaciones en línea, Inicio igual tiene qué mostrar. */
    val isEmpty: Boolean
        get() = trackCount == 0 && recommendations.forYou == null && !recommendations.needsOnboarding
}

/** Estado de ánimo elegido arriba de Inicio y su lista (null mientras se arma). */
data class MoodState(val mood: Mood, val mix: Mix?)

@HiltViewModel
class HomeViewModel @Inject constructor(
    library: LibraryRepository,
    playlists: PlaylistRepository,
    private val scanner: LibraryScanner,
    private val recommender: Recommender,
    config: LibraryConfig,
    private val preloader: AudioPreloader,
    private val quickAccess: QuickAccessRepository,
) : ViewModel() {

    private val size = config.homeSectionSize
    private val mood = MutableStateFlow<MoodState?>(null)
    private var moodJob: Job? = null

    /** Canciones cuya URL ya se pidió por adelantado: cada una una sola vez mientras Inicio está abierto. */
    private val prefetched = HashSet<String>()

    private val sections = combine(
        library.observeMostPlayed(size),
        library.observeRecentlyPlayed(size),
        library.observeRecentlyAdded(size),
        playlists.observePlaylists(),
        library.observeTrackCount(),
    ) { mostPlayed, recent, added, lists, count ->
        HomeUiState(
            loading = false,
            trackCount = count,
            // Sin historial suficiente, la selección rápida se arma con lo más nuevo.
            quickPicks = mostPlayed.takeIf { it.size >= MIN_QUICK_PICKS } ?: added,
            listenAgain = recent,
            recentlyAdded = added,
            playlists = lists,
        )
    }

    private val recommendations = recommender.observeHome().onStart { emit(HomeRecommendations()) }

    /**
     * Mientras la pantalla está a la vista, "Selección rápida", "Volver a escuchar" y las recomendaciones no se
     * reordenan: si no, al tocar una canción la lista cambia bajo el dedo (lo que suena pasa a ser "lo más
     * reciente" y el recomendador se actualiza cada pocas escuchas). Al volver a Inicio (tras 5 s fuera) el flujo
     * se reinicia y todo se recalcula.
     */
    private val refreshes = MutableStateFlow(0)
    private val _refreshing = MutableStateFlow(false)

    /** Mientras se recalculan las recomendaciones al deslizar hacia abajo en Inicio. */
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    val uiState: StateFlow<HomeUiState> = combine(sections, scanner.state, recommendations, mood, refreshes) {
            state,
            scan,
            recs,
            mood,
            round,
        ->
        round to state.copy(scanning = scan is ScanState.Scanning, recommendations = recs, mood = mood)
    }.scan(null as Pair<Int, HomeUiState>?) { previousPair, currentPair ->
        val (round, current) = currentPair
        // Al deslizar para actualizar (otra vuelta) sí se acepta el orden nuevo.
        if (previousPair == null || previousPair.second.loading || previousPair.first != round) {
            currentPair
        } else {
            val previous = previousPair.second
            round to current.copy(
                quickPicks = stableOrder(previous.quickPicks, current.quickPicks),
                listenAgain = stableOrder(previous.listenAgain, current.listenAgain),
                recommendations = stableRecommendations(previous.recommendations, current.recommendations),
            )
        }
    }.filterNotNull()
        .map { it.second }
        .onEach { prefetchFirst(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), HomeUiState())

    fun rescan() {
        viewModelScope.launch { scanner.scan() }
    }

    /** Deslizar hacia abajo en Inicio: recomendaciones nuevas (y lo de "Selección rápida" se reordena). */
    fun refresh() {
        if (_refreshing.value) return
        _refreshing.value = true
        // El Acceso rápido también cambia (sin salirse de lo que escuchas).
        quickAccess.reshuffle()
        // Los catálogos en línea pueden tardar mucho: la ruedita espera unos segundos y, si aún no terminan, lo nuevo
        // aparece cuando llegue (otra vuelta acepta el orden nuevo).
        val work = viewModelScope.launch {
            try {
                recommender.refreshNow()
            } catch (e: CancellationException) {
                throw e
            } catch (
                // Sin red o el recomendador falló: queda lo que ya se veía.
                @Suppress("TooGenericExceptionCaught", "SwallowedException") _: Exception,
            ) {
                Unit
            }
            prefetched.clear()
            refreshes.value++
        }
        viewModelScope.launch {
            withTimeoutOrNull(SPINNER_MAX_MS) { work.join() }
            refreshes.value++
            _refreshing.value = false
        }
    }

    /** Tocar el mismo estado de ánimo otra vez lo quita. */
    fun selectMood(selected: Mood) {
        moodJob?.cancel()
        if (mood.value?.mood == selected) {
            mood.value = null
            return
        }
        mood.value = MoodState(selected, null)
        moodJob = viewModelScope.launch {
            val mix = try {
                recommender.mood(selected)
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") _: Exception,
            ) {
                null
            }
            mood.value = MoodState(selected, mix ?: Mix("mood-${selected.name}", MixKind.MOOD, selected.name, emptyList()))
        }
    }

    /**
     * Deja listas por adelantado las primeras canciones en línea de cada sección (y del estado de ánimo elegido): al
     * tocarlas suenan casi al instante. Primero la primera columna de "Selecciones rápidas" (con internet es el mix "Para
     * ti", lo de arriba y lo que más se toca: en el teléfono, de esa columna sonaban en ~150 ms las 2 que se precargaban y
     * en ~1150 ms las otras 2). Pocas y una sola vez cada una, para no gastar datos ni pedirle de más a YouTube.
     */
    private fun prefetchFirst(state: HomeUiState) {
        val recs = state.recommendations
        val quick = recs.forYou?.tracks.orEmpty().filter { it.isRemote }.take(PREFETCH_QUICK_PICKS) +
            // La próxima actualización (al deslizar) también suena al instante.
            recs.upcoming.firstOrNull()?.tracks.orEmpty().filter { it.isRemote }.take(PREFETCH_PER_SECTION)
        val mixes = listOfNotNull(state.mood?.mix, recs.similarTo, recs.discoveries, recs.aiDiscoveries) + recs.clusterMixes
        val pending = (quick + mixes.flatMap { mix -> mix.tracks.filter { it.isRemote }.take(PREFETCH_PER_SECTION) })
            .mapNotNull { RemoteTrack.parseUri(it.uri) }
            .distinct()
            .filter { (source, id) -> "${source.key}:$id" !in prefetched }
            .take(PREFETCH_MAX)
        if (pending.isEmpty()) return
        pending.forEach { (source, id) -> prefetched += "${source.key}:$id" }
        viewModelScope.launch { prefetchQuietly(pending) }
    }

    private suspend fun prefetchQuietly(items: List<Pair<TrackSource, String>>) {
        try {
            preloader.preload(items)
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") _: Exception,
        ) {
            // Solo era una ayuda: al tocarla se resuelve como siempre.
        }
    }

    internal companion object {
        /**
         * Conserva el orden que ya se mostró: quedan las que siguen (con sus datos nuevos, p. ej. "Me gusta"),
         * las nuevas van al final.
         */
        fun stableOrder(shown: List<Track>, fresh: List<Track>): List<Track> {
            val freshById = fresh.associateBy { it.id }
            val kept = shown.mapNotNull { freshById[it.id] }
            val keptIds = kept.mapTo(HashSet()) { it.id }
            return kept + fresh.filter { it.id !in keptIds }
        }

        /** Lo ya mostrado se queda; solo entra lo nuevo si antes no había nada (o cambió el arranque en frío). */
        fun stableRecommendations(shown: HomeRecommendations, fresh: HomeRecommendations): HomeRecommendations {
            val shownSomething = shown.forYou != null || shown.clusterMixes.isNotEmpty() || shown.discoveries != null
            // Las provisionales (sin internet todavía) sí se reemplazan una vez, cuando llegan las completas.
            val replace = !shownSomething || shown.provisional || shown.needsOnboarding != fresh.needsOnboarding
            return if (replace) fresh else shown
        }

        const val MIN_QUICK_PICKS = 4
        const val STOP_TIMEOUT_MS = 5_000L

        /** Lo más que se ve la ruedita al deslizar para actualizar. */
        const val SPINNER_MAX_MS = 3_000L

        /** Primeras canciones de cada sección que se dejan listas, y cuántas como máximo cada vez que cambia Inicio. */
        const val PREFETCH_PER_SECTION = 2

        /** La primera columna de "Selecciones rápidas" (el mix "Para ti"): las 4 que se ven sin deslizar. */
        const val PREFETCH_QUICK_PICKS = 4
        const val PREFETCH_MAX = 10
    }
}
