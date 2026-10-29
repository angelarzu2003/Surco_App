package dev.angel.sonora.feature.library

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.model.FolderSummary
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.repository.LibraryRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class CollectionUiState(
    val loading: Boolean = true,
    val type: CollectionType = CollectionType.LIKED,
    /** null = la pantalla pone el texto (p. ej. "Canciones que te gustan" o "Artista desconocido"). */
    val title: String? = null,
    val subtitle: String? = null,
    val artworkUri: String? = null,
    val tracks: List<Track> = emptyList(),
)

@HiltViewModel
class CollectionViewModel @Inject constructor(savedState: SavedStateHandle, private val library: LibraryRepository) : ViewModel() {

    private val type: CollectionType = savedState.get<String>(CollectionArgs.TYPE)
        ?.let { name -> CollectionType.entries.firstOrNull { it.name == name } }
        ?: CollectionType.LIKED
    private val value: String = savedState.get<String>(CollectionArgs.VALUE).orEmpty()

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
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), CollectionUiState(type = type))

    /** Solo "Me gusta" tiene un orden propio que el usuario puede cambiar (las demás se ordenan solas). */
    val reorderable: Boolean get() = type == CollectionType.LIKED

    fun moveLiked(track: Track, toIndex: Int) {
        viewModelScope.launch { library.moveLiked(track.id, toIndex) }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
