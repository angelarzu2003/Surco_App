package dev.angel.sonora.feature.library

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.nullOnFault
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.AlbumSummary
import dev.angel.sonora.core.domain.model.ArtistMatch
import dev.angel.sonora.core.domain.model.FolderSummary
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.streaming.Downloader
import dev.angel.sonora.core.domain.streaming.OnlineCatalog
import dev.angel.sonora.core.ui.flight.CoverKey
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class CollectionUiState(
    val loading: Boolean = true,
    val type: CollectionType = CollectionType.LIKED,
    /** null = la pantalla pone el texto (p. ej. "Canciones que te gustan" o "Artista desconocido"). */
    val title: String? = null,
    val subtitle: String? = null,
    val artworkUri: String? = null,
    val tracks: List<Track> = emptyList(),
)

/**
 * Un álbum en la cuadrícula del artista: de la biblioteca ([albumId]) o encontrado en línea ([onlineTracks]).
 */
data class ArtistAlbum(
    val key: String,
    val title: String,
    val artworkUri: String?,
    val trackCount: Int,
    val year: Int? = null,
    val albumId: Long? = null,
    val onlineTracks: List<RemoteTrack> = emptyList(),
) {
    val isOnline: Boolean get() = albumId == null
}

/** Estado de "Descargar todos los álbumes". */
sealed interface DownloadAllState {
    data object Idle : DownloadAllState
    data object Preparing : DownloadAllState
    data class Queued(val count: Int) : DownloadAllState

    /** Ya estaba todo descargado (o solo hay canciones del teléfono). */
    data object NothingToDo : DownloadAllState
}

@HiltViewModel
class CollectionViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val library: LibraryRepository,
    private val catalog: OnlineCatalog,
    private val downloader: Downloader,
) : ViewModel(screenScope()) {

    private val type: CollectionType = savedState.get<String>(CollectionArgs.TYPE)
        ?.let { name -> CollectionType.entries.firstOrNull { it.name == name } }
        ?: CollectionType.LIKED
    private val value: String = savedState.get<String>(CollectionArgs.VALUE).orEmpty()

    /** Para que la portada viaje desde donde se abrió; "Me gusta" y las carpetas no tienen. */
    val coverKey: String? = when (type) {
        CollectionType.ALBUM -> value.toLongOrNull()?.let(CoverKey::album)
        CollectionType.ARTIST -> CoverKey.artist(value)
        CollectionType.GENRE -> CoverKey.genre(value)
        CollectionType.LIKED, CollectionType.FOLDER -> null
    }

    private val filter: TrackFilter = when (type) {
        CollectionType.ALBUM -> TrackFilter.Album(value.toLongOrNull() ?: -1)
        CollectionType.ARTIST -> TrackFilter.Artist(value)
        CollectionType.GENRE -> TrackFilter.Genre(value)
        CollectionType.FOLDER -> TrackFilter.Folder(value)
        CollectionType.LIKED -> TrackFilter.Liked
    }

    private val header: Flow<Pair<String?, String?>> = when (type) {
        CollectionType.ALBUM -> library.observeAlbum(value.toLongOrNull() ?: -1)
            .map { album -> album?.title to album?.artist }

        CollectionType.ARTIST -> flowOf(value.ifEmpty { null } to null)

        CollectionType.GENRE -> flowOf(value to null)

        CollectionType.FOLDER -> flowOf(FolderSummary(value, 0, null).name to value)

        CollectionType.LIKED -> flowOf(null to null)
    }

    val uiState: StateFlow<CollectionUiState> =
        combine(header, library.observeTracks(filter)) { (title, subtitle), tracks ->
            CollectionUiState(
                loading = false,
                type = type,
                title = title,
                subtitle = subtitle,
                artworkUri = tracks.firstNotNullOfOrNull { it.artworkUri },
                tracks = tracks,
            )
        }.keepTrying().stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), CollectionUiState(type = type))

    /** Álbumes del artista: primero los de tu biblioteca y después los que se encuentran en línea. */
    val albums: StateFlow<List<ArtistAlbum>> = if (type != CollectionType.ARTIST || value.isBlank()) {
        flowOf(emptyList())
    } else {
        combine(localAlbums(), onlineAlbums()) { local, online ->
            val known = local.mapTo(HashSet()) { it.title.normalized() }
            local + online.filterNot { it.title.normalized() in known }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    private val _downloadAll = MutableStateFlow<DownloadAllState>(DownloadAllState.Idle)
    val downloadAll: StateFlow<DownloadAllState> = _downloadAll.asStateFlow()

    private fun localAlbums(): Flow<List<ArtistAlbum>> = library.observeAlbums().map { all ->
        all.filter { it.artist.equals(value, ignoreCase = true) }
            .sortedWith(compareByDescending<AlbumSummary> { it.year ?: 0 }.thenBy { it.title.lowercase() })
            .map { ArtistAlbum("l${it.id}", it.title, it.artworkUri, it.trackCount, it.year, albumId = it.id) }
    }.keepTrying()

    /** Lo ya encontrado en línea: al volver de un álbum sale enseguida. Antes se quitaba, se buscaba otra vez y la lista saltaba. */
    private var foundOnline: List<ArtistAlbum>? = null

    /** Busca al artista en los catálogos y agrupa por álbum lo que sea suyo. Sin red, no aparece nada extra. */
    private fun onlineAlbums(): Flow<List<ArtistAlbum>> = flow {
        emit(foundOnline.orEmpty())
        if (foundOnline != null) return@flow
        val found = try {
            catalog.search(value)
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            Faults.note(ErrorCode.SEARCH_ARTIST, e)
            return@flow
        }
        val albums = found.bySource.values.flatten()
            .filter { it.album.isNotBlank() && ArtistMatch.isBy(value, it.artist) }
            .distinctBy { "${it.title.normalized()}|${it.album.normalized()}" }
            .groupBy { it.album.normalized() }
            .map { (key, tracks) ->
                ArtistAlbum(
                    key = "o$key",
                    title = tracks.first().album,
                    artworkUri = tracks.firstNotNullOfOrNull { it.artworkUrl },
                    trackCount = tracks.size,
                    onlineTracks = tracks,
                )
            }
            .sortedByDescending { it.trackCount }
        // Vacío porque una fuente no respondió: la próxima vez se vuelve a buscar.
        if (albums.isNotEmpty() || found.failed.isEmpty()) foundOnline = albums
        emit(albums)
    }

    /**
     * Descarga todo el catálogo del artista: las canciones en línea de tu biblioteca que aún no están en el
     * teléfono y las de cada álbum encontrado en línea. Las que ya están descargadas se saltan.
     */
    fun downloadAllAlbums() {
        if (_downloadAll.value == DownloadAllState.Preparing) return
        _downloadAll.value = DownloadAllState.Preparing
        // Las descargas quedan pedidas aunque salgas del artista enseguida.
        viewModelScope.launch {
            val queued = nullOnFault(ErrorCode.DOWNLOAD_UPKEEP) { withContext(NonCancellable) { queueAllAlbums() } }
            // Si no se pudieron pedir (el teléfono lleno), el botón vuelve a servir en vez de quedarse preparando.
            _downloadAll.value = queued ?: DownloadAllState.Idle
        }
    }

    private suspend fun queueAllAlbums(): DownloadAllState {
        val fromLibrary = uiState.value.tracks.filter { it.isRemote && !it.downloaded }
        val online = albums.value.flatMap { it.onlineTracks }
        val saved = try {
            if (online.isEmpty()) emptyList() else catalog.save(online)
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            Faults.note(ErrorCode.SEARCH_ALBUM, e)
            emptyList()
        }
        val pending = (fromLibrary + saved.filter { it.isRemote && !it.downloaded }).distinctBy { it.id }
        if (pending.isEmpty()) return DownloadAllState.NothingToDo
        downloader.enqueue(pending)
        return DownloadAllState.Queued(pending.size)
    }

    /** Solo "Me gusta" tiene un orden propio que el usuario puede cambiar (las demás se ordenan solas). */
    val reorderable: Boolean get() = type == CollectionType.LIKED

    fun moveLiked(track: Track, toIndex: Int) {
        viewModelScope.launch { library.moveLiked(track.id, toIndex) }
    }

    private fun String.normalized(): String = lowercase().trim()

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
