package dev.angel.sonora.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.nullOnFault
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.Download
import dev.angel.sonora.core.domain.model.Mix
import dev.angel.sonora.core.domain.model.PlayOrigin
import dev.angel.sonora.core.domain.model.RecommendationReason
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.playback.PlaybackController
import dev.angel.sonora.core.domain.recommendation.Recommender
import dev.angel.sonora.core.domain.repository.ArtworkFixer
import dev.angel.sonora.core.domain.repository.ArtworkLookup
import dev.angel.sonora.core.domain.repository.DownloadStore
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.LibraryScanner
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.domain.streaming.Downloader
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.OnlineCatalog
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/** Avisos que la UI muestra como snackbar. */
sealed interface ActionEvent {
    data object OpenFailed : ActionEvent
    data object Unavailable : ActionEvent
    data class DownloadStarted(val title: String) : ActionEvent
    data object DownloadRemoved : ActionEvent

    /** No se logró bajar el otro formato; la canción sigue descargada como estaba. */
    data class FormatKept(val title: String) : ActionEvent

    /** No abrió y sonó la siguiente. */
    data class SongSkipped(val title: String, val fileMissing: Boolean) : ActionEvent
    data class RadioStarted(val title: String) : ActionEvent
    data object RadioEmpty : ActionEvent
    data class Deleted(val count: Int) : ActionEvent
    data class Artwork(val track: Track, val result: ArtworkLookup) : ActionEvent
    data class MixDownloadQueued(val count: Int) : ActionEvent

    /** Al tocar: juntar las 50 (radios de sus canciones) tarda unos segundos y antes no se veía nada. */
    data object MixDownloadPreparing : ActionEvent
    data class ArtistBlocked(val artist: String) : ActionEvent
}

/**
 * Implementa las acciones sobre canciones que cualquier pantalla puede pedir. Tiene una función por acción del menú
 * de canción (reproducir, radio, descargar, borrar…): separarlas no aclararía nada.
 */
@Suppress("TooManyFunctions")
@HiltViewModel
class TrackActionsViewModel @Inject constructor(
    private val playback: PlaybackController,
    private val library: LibraryRepository,
    private val catalog: OnlineCatalog,
    private val downloader: Downloader,
    private val downloads: DownloadStore,
    private val recommender: Recommender,
    private val scanner: LibraryScanner,
    private val artwork: ArtworkFixer,
    private val infiniteMix: InfiniteMix,
    private val settings: SettingsRepository,
    network: NetworkStatus,
) : ViewModel(screenScope()) {

    val canStream: StateFlow<Boolean> = network.canStream

    /** No se escucha en línea por el ajuste "Solo descargadas", no por falta de red. */
    val downloadedOnly: StateFlow<Boolean> = network.downloadedOnly

    private val _events = Channel<ActionEvent>(Channel.BUFFERED)
    val events: Flow<ActionEvent> = _events.receiveAsFlow()

    init {
        viewModelScope.launch { downloader.formatFailures.collect { _events.send(ActionEvent.FormatKept(it)) } }
        viewModelScope.launch { playback.skipped.collect { _events.send(ActionEvent.SongSkipped(it.title, it.fileMissing)) } }
    }

    /** Apaga "Solo descargadas" desde el aviso que lo menciona. */
    fun listenOnline() {
        viewModelScope.launch { settings.updateStreaming { it.copy(offlineMode = false) } }
    }

    /** Sin red solo entra a la cola lo que suena sin conexión; si se tocó algo que no, se avisa. */
    fun play(tracks: List<Track>, startIndex: Int, shuffle: Boolean, origin: PlayOrigin = PlayOrigin.MANUAL, from: String? = null) {
        if (canStream.value || tracks.all { it.playableOffline }) {
            playback.play(tracks, startIndex, shuffle, origin, from)
            return
        }
        val chosen = tracks.getOrNull(startIndex)
        val playable = tracks.filter { it.playableOffline }
        if ((chosen != null && !chosen.playableOffline) || playable.isEmpty()) {
            viewModelScope.launch { _events.send(ActionEvent.Unavailable) }
            return
        }
        playback.play(playable, playable.indexOf(chosen).coerceAtLeast(0), shuffle, origin, from)
    }

    /** La radio se arma en el teléfono (y con los catálogos abiertos si hay red); suena en cuanto está lista. */
    fun startRadio(track: Track) = playRadio(track.title) { recommender.radio(track) }

    /** Radio de un artista (página del artista): suena en cuanto está lista. */
    fun startArtistRadio(name: String) = playRadio(name) { recommender.artistRadio(name) }

    private fun playRadio(title: String, build: suspend () -> Mix) {
        viewModelScope.launch {
            val mix = try {
                build()
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                Faults.note(ErrorCode.PLAY_RADIO, e)
                null
            }
            if (mix == null || mix.tracks.size < MIN_RADIO) {
                _events.send(ActionEvent.RadioEmpty)
            } else {
                play(mix.tracks, 0, shuffle = false, PlayOrigin.RECOMMENDATION)
                _events.send(ActionEvent.RadioStarted(title))
            }
        }
    }

    /**
     * Suena ya y la radio llega detrás: en cuanto el recomendador responde, sus canciones se suman a la cola (si
     * mientras tanto se puso otra cosa, no se toca).
     */
    fun playAsRadio(track: Track, from: String?) {
        play(listOf(track), 0, shuffle = false, PlayOrigin.RECOMMENDATION, from)
        viewModelScope.launch {
            val mix = try {
                recommender.radio(track)
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                Faults.note(ErrorCode.PLAY_RADIO, e)
                null
            }
            val rest = mix?.tracks?.filterNot { it.id == track.id }.orEmpty()
            val queue = playback.state.value.queue
            if (rest.isNotEmpty() && queue.size == 1 && queue.first().trackId == track.id) playback.appendRecommended(rest)
        }
    }

    /** "No recomendar a este artista": el recomendador lo deja fuera y avisa. */
    fun blockArtist(artist: String) {
        viewModelScope.launch {
            recommender.blockArtist(artist)
            _events.send(ActionEvent.ArtistBlocked(artist))
        }
    }

    /** Por qué se recomendó (para el menú ⋮); null si no vino del recomendador o si la mezcla salió de ella misma. */
    suspend fun reason(track: Track): RecommendationReason? = nullOnFault(ErrorCode.DATA_DATABASE) { recommender.explain(track.id) }
        ?.takeUnless { it == RecommendationReason.SimilarTo(track.title, track.artist) }

    fun playNext(tracks: List<Track>) = playback.playNext(tracks)

    fun addToQueue(tracks: List<Track>) = playback.addToQueue(tracks)

    fun toggleLike(track: Track) {
        viewModelScope.launch { library.setLiked(track.id, !track.liked) }
    }

    /** Guarda los resultados en línea (necesitan id para cola, historial y listas) y reproduce. */
    fun playRemote(tracks: List<RemoteTrack>, startIndex: Int, from: String? = null) = withSaved(tracks) { saved ->
        val start = saved.indexOfFirst { it.uri == tracks.getOrNull(startIndex)?.uri }.coerceAtLeast(0)
        play(saved, start, shuffle = false, from = from)
    }

    fun withSavedTrack(track: RemoteTrack, action: (Track) -> Unit) = withSaved(listOf(track)) { saved -> saved.firstOrNull()?.let(action) }

    fun download(tracks: List<Track>) {
        viewModelScope.launch {
            downloader.enqueue(tracks)
            tracks.singleOrNull()?.let { _events.send(ActionEvent.DownloadStarted(it.title)) }
        }
    }

    /** Sin [tracks]: las próximas de la cola que suena. */
    fun downloadMix(tracks: List<Track>?) {
        viewModelScope.launch { _events.send(ActionEvent.MixDownloadPreparing) }
        val queued: (Int) -> Unit = { count -> viewModelScope.launch { _events.send(ActionEvent.MixDownloadQueued(count)) } }
        if (tracks == null) infiniteMix.downloadUpNext(queued) else infiniteMix.downloadMix(tracks, queued)
    }

    /** Guarda la versión elegida y la descarga en ese formato. */
    fun downloadOption(track: RemoteTrack, format: StreamCandidate) = withSaved(listOf(track)) { saved ->
        viewModelScope.launch {
            downloader.enqueue(saved, preferred = format)
            _events.send(ActionEvent.DownloadStarted(track.title))
        }
    }

    fun removeDownload(track: Track) {
        viewModelScope.launch {
            downloader.remove(track)
            _events.send(ActionEvent.DownloadRemoved)
        }
    }

    fun observeDownload(track: Track): Flow<Download?> = downloads.observe(track.id)

    /** Busca la carátula de esta canción en internet, la descarga y la liga (reemplaza la que tenga). */
    fun findArtwork(track: Track) {
        viewModelScope.launch { _events.send(ActionEvent.Artwork(track, artwork.findFor(track))) }
    }

    /** Ya se borraron los archivos: salen de la cola (sonarían a un archivo que no existe) y de la biblioteca. */
    fun onDeletedFromDevice(tracks: List<Track>) {
        val ids = tracks.filter { !it.isRemote }.mapTo(HashSet()) { it.id }
        playback.state.value.queue.withIndex()
            .filter { it.value.trackId in ids }
            .map { it.index }
            .sortedDescending()
            .forEach(playback::removeQueueItem)
        viewModelScope.launch {
            scanner.scan()
            _events.send(ActionEvent.Deleted(ids.size))
        }
    }

    private fun withSaved(tracks: List<RemoteTrack>, action: (List<Track>) -> Unit) {
        viewModelScope.launch {
            val saved = try {
                catalog.save(tracks)
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                Faults.note(ErrorCode.LIBRARY_SAVE_ONLINE, e)
                emptyList()
            }
            if (saved.isEmpty()) _events.send(ActionEvent.OpenFailed) else action(saved)
        }
    }

    private companion object {
        /** La semilla y al menos una más. */
        const val MIN_RADIO = 2
    }
}
