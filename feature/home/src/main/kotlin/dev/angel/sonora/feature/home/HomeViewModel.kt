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
import dev.angel.sonora.core.domain.model.ScanState
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.recommendation.Recommender
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.LibraryScanner
import dev.angel.sonora.core.domain.repository.PlaylistRepository
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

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
) : ViewModel() {

    private val size = config.homeSectionSize
    private val mood = MutableStateFlow<MoodState?>(null)
    private var moodJob: Job? = null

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
    val uiState: StateFlow<HomeUiState> = combine(sections, scanner.state, recommendations, mood) { state, scan, recs, mood ->
        state.copy(scanning = scan is ScanState.Scanning, recommendations = recs, mood = mood)
    }.scan(null as HomeUiState?) { previous, current ->
        if (previous == null || previous.loading) {
            current
        } else {
            current.copy(
                quickPicks = stableOrder(previous.quickPicks, current.quickPicks),
                listenAgain = stableOrder(previous.listenAgain, current.listenAgain),
                recommendations = stableRecommendations(previous.recommendations, current.recommendations),
            )
        }
    }.filterNotNull().stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), HomeUiState())

    fun rescan() {
        viewModelScope.launch { scanner.scan() }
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
    }
}
