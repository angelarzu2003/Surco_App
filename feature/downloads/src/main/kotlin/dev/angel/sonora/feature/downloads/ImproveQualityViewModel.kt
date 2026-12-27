package dev.angel.sonora.feature.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.DownloadSpaceProblem
import dev.angel.sonora.core.domain.model.DownloadStorage
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.domain.streaming.DownloadSpace
import dev.angel.sonora.core.domain.streaming.Downloader
import dev.angel.sonora.core.domain.streaming.ImprovableSong
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.QualityImprover
import dev.angel.sonora.core.domain.streaming.QualityOption
import dev.angel.sonora.core.domain.streaming.QualityReview
import dev.angel.sonora.core.domain.streaming.ReviewStatus
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Una canción de "Elegir": la versión que se bajaría ([option]) y si está palomeada. */
data class SongChoice(val song: ImprovableSong, val option: QualityOption, val selected: Boolean) {
    val id: TrackId get() = song.track.id
}

data class ImproveQualityUiState(
    val review: QualityReview,
    val choices: List<SongChoice> = emptyList(),
    /** Hasta qué calidad; null = la más alta que haya de cada canción. */
    val limit: QualityLevel? = null,
    val leftovers: List<Track> = emptyList(),
    val connection: Connection = Connection(),
    val storage: DownloadStorage? = null,
) {
    val step: ReviewStep = review.step

    /** Las que se bajan con "Descargar". */
    val selected: List<SongChoice> = choices.filter { it.selected }
    val anyAvailable: Boolean = choices.any { it.song.available }
    val allSelected: Boolean = anyAvailable && choices.all { it.selected || !it.song.available }

    /** Las calidades que hay para elegir, de mejor a peor. */
    val levels: List<QualityLevel> = choices.flatMap { choice -> choice.song.options.map { it.candidate.quality } }.distinct().sorted()

    /** Lo que pesan juntas las elegidas; si de alguna no se sabe, no se cuenta y [sizeKnown] es false. */
    val selectedBytes: Long = selected.sumOf { it.option.sizeBytes ?: 0 }
    val sizeKnown: Boolean = selected.all { it.option.sizeBytes != null }
    val spaceProblem: DownloadSpaceProblem? = storage?.takeIf { selected.isNotEmpty() }?.problemFor(selectedBytes)
}

/** Con qué red se trabaja. */
data class Connection(
    /** "Solo descargadas" está encendido: no se busca en internet por decisión del usuario. */
    val downloadedOnly: Boolean = false,
    /** "Descargar solo con Wi-Fi". */
    val wifiOnly: Boolean = false,
    val metered: Boolean = false,
) {
    val waitsForWifi: Boolean get() = wifiOnly && metered
}

/** En qué va la búsqueda, como se cuenta en la pantalla. */
enum class ReviewStep { NOTHING_TO_IMPROVE, NOT_STARTED, SEARCHING, WAITING_NETWORK, RESTING, PAUSED, DONE }

internal val QualityReview.step: ReviewStep
    get() = when {
        status == ReviewStatus.RUNNING -> ReviewStep.SEARCHING
        status == ReviewStatus.WAITING_NETWORK -> ReviewStep.WAITING_NETWORK
        status == ReviewStatus.RESTING -> ReviewStep.RESTING
        total == 0 -> ReviewStep.NOTHING_TO_IMPROVE
        reviewed == 0 -> ReviewStep.NOT_STARTED
        finished -> ReviewStep.DONE
        else -> ReviewStep.PAUSED
    }

/** "Mejorar calidad": analizar toda la música y elegir de cuáles bajar una versión mejor, y en qué calidad. */
@HiltViewModel
class ImproveQualityViewModel @Inject constructor(
    private val improver: QualityImprover,
    private val downloader: Downloader,
    settings: SettingsRepository,
    network: NetworkStatus,
    space: DownloadSpace,
) : ViewModel(screenScope()) {
    private val picks = MutableStateFlow(Picks())

    private val connection: Flow<Connection> =
        combine(network.downloadedOnly, settings.settings.map { it.streaming.downloadOnWifiOnly }, network.isMetered, ::Connection)

    /** Calcular el espacio libre le toma a Android un par de segundos: la pantalla no lo espera. */
    private val storage: Flow<DownloadStorage?> = flow {
        emit(null)
        emitAll(space.observe())
    }

    /** null mientras se lee la biblioteca. */
    val state: StateFlow<ImproveQualityUiState?> = combine(
        improver.review,
        combine(improver.songs, picks, ::Pair),
        improver.leftovers,
        connection,
        storage,
    ) { review, (songs, picks), leftovers, connection, storage ->
        ImproveQualityUiState(review, songs.map(picks::choiceFor), picks.limit, leftovers, connection, storage)
    }.flowOn(Dispatchers.Default)
        // "En pausa" solo si se pausó: las canciones que llegaron después de terminar se buscan sin tener que tocar "Seguir".
        .onEach { if (it.step == ReviewStep.PAUSED) improver.resume(newSongs = true) }
        .keepTrying(ErrorCode.LIBRARY_BETTER_VERSION)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /** Empieza o sigue; con [again], también repite las que no tenían nada mejor. */
    fun analyze(again: Boolean = false) {
        viewModelScope.launch { improver.analyze(again) }
    }

    fun pause() {
        viewModelScope.launch { improver.pause() }
    }

    fun toggle(id: TrackId) = picks.update { it.copy(off = if (id in it.off) it.off - id else it.off + id) }

    /** Palomea todas o, si ya lo estaban, las quita. */
    fun toggleAll() {
        val now = state.value ?: return
        picks.update { it.copy(off = if (now.allSelected) now.choices.mapTo(HashSet()) { choice -> choice.id } else emptySet()) }
    }

    /** Para todas; lo que se había elegido en una sola deja de contar. */
    fun limitTo(level: QualityLevel?) = picks.update { it.copy(limit = level, own = emptyMap()) }

    /** Para una sola; elegirle calidad también la palomea. */
    fun pick(id: TrackId, level: QualityLevel) = picks.update { it.copy(own = it.own + (id to level), off = it.off - id) }

    /** Devuelve cuántas se pidieron. */
    fun download(): Int {
        val selected = state.value?.selected.orEmpty()
        if (selected.isNotEmpty()) improver.improve(selected.associate { it.id to it.option })
        return selected.size
    }

    /** Las versiones de antes que eran descargas; las del teléfono las borra Android con su permiso. */
    fun removeDownloads(tracks: List<Track>) {
        viewModelScope.launch { tracks.filter { it.isRemote }.forEach { downloader.remove(it) } }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

/** Lo elegido en la pestaña: mientras no se diga otra cosa, todas y en la calidad más alta. */
private data class Picks(
    val limit: QualityLevel? = null,
    val off: Set<TrackId> = emptySet(),
    /** La calidad que se eligió para una canción en particular. */
    val own: Map<TrackId, QualityLevel> = emptyMap(),
) {
    fun choiceFor(song: ImprovableSong): SongChoice {
        val id = song.track.id
        val chosen = own[id]?.let { level -> song.options.firstOrNull { it.candidate.quality == level } }
        return SongChoice(song, chosen ?: song.best(limit), selected = song.available && id !in off)
    }
}
