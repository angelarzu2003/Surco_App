package dev.angel.sonora.feature.library

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.nullOnFault
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.AlbumSummary
import dev.angel.sonora.core.domain.model.ArtistSummary
import dev.angel.sonora.core.domain.model.FolderSummary
import dev.angel.sonora.core.domain.model.GenreSummary
import dev.angel.sonora.core.domain.model.MusicFolder
import dev.angel.sonora.core.domain.model.Playlist
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.PlaylistImportResult
import dev.angel.sonora.core.domain.model.PlaylistSnapshot
import dev.angel.sonora.core.domain.model.ScanProgress
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.model.TrackSort
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.LibraryScanner
import dev.angel.sonora.core.domain.repository.PlaylistRepository
import dev.angel.sonora.core.domain.repository.PlaylistTransfer
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class LibraryTab { SONGS, PLAYLISTS, ALBUMS, ARTISTS, GENRES, FOLDERS }

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val library: LibraryRepository,
    private val playlistRepository: PlaylistRepository,
    private val transfer: PlaylistTransfer,
    private val scanner: LibraryScanner,
) : ViewModel(screenScope()) {

    val tab: StateFlow<LibraryTab> = savedState.getStateFlow(KEY_TAB, LibraryTab.SONGS)
    val sort: StateFlow<TrackSort> = savedState.getStateFlow(KEY_SORT, TrackSort.TITLE)
    val gridView: StateFlow<Boolean> = savedState.getStateFlow(KEY_GRID, false)
    val hiResOnly: StateFlow<Boolean> = savedState.getStateFlow(KEY_HI_RES, false)

    private val _selection = MutableStateFlow<Set<TrackId>>(emptySet())
    val selection: StateFlow<Set<TrackId>> = _selection.asStateFlow()

    // Cada lista solo se consulta mientras su pestaña está visible (WhileSubscribed).
    val playlists: StateFlow<List<Playlist>?> = playlistRepository.observePlaylists().asState()

    /** La lista completa: solo la pide la barra de selección (y "reproducir desde aquí", una vez). */
    @OptIn(ExperimentalCoroutinesApi::class)
    val songs: StateFlow<List<Track>?> = combine(sort, hiResOnly) { sort, hiRes -> sort to hiRes }
        .flatMapLatest { (sort, hiRes) -> library.observeTracks(songsFilter(hiRes), sort) }
        .asState()

    /** La pestaña Canciones por páginas: con miles de canciones solo se lee lo que se ve. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val songPages: Flow<PagingData<Track>> = combine(sort, hiResOnly) { sort, hiRes -> sort to hiRes }
        .flatMapLatest { (sort, hiRes) -> library.pageTracks(songsFilter(hiRes), sort) }
        .cachedIn(viewModelScope)

    /** Al tocar una canción la cola es toda la lista (en el orden que se ve). */
    suspend fun allSongs(): List<Track> = library.observeTracks(songsFilter(hiResOnly.value), sort.value).first()

    private fun songsFilter(hiRes: Boolean): TrackFilter = if (hiRes) TrackFilter.HiRes else TrackFilter.All
    val albums: StateFlow<List<AlbumSummary>?> = library.observeAlbums().asState()
    val artists: StateFlow<List<ArtistSummary>?> = library.observeArtists().asState()
    val genres: StateFlow<List<GenreSummary>?> = library.observeGenres().asState()
    val folders: StateFlow<List<FolderSummary>?> = library.observeFolders().asState()
    val musicFolders: StateFlow<List<MusicFolder>> = scanner.musicFolders
    val phoneAccess: StateFlow<Boolean> = scanner.phoneAccess
    val scanProgress: StateFlow<ScanProgress?> = scanner.scanProgress

    fun addFolder(uri: String) {
        viewModelScope.launch { scanner.addFolder(uri) }
    }

    fun removeFolder(uri: String) {
        viewModelScope.launch { scanner.removeFolder(uri) }
    }

    fun replaceFolder(old: String, new: String) {
        viewModelScope.launch { scanner.replaceFolder(old, new) }
    }

    fun rescan() {
        viewModelScope.launch { scanner.scan() }
    }

    fun selectTab(tab: LibraryTab) {
        savedState[KEY_TAB] = tab
        clearSelection()
        playlistPicker.clear()
    }

    fun setSort(sort: TrackSort) {
        savedState[KEY_SORT] = sort
    }

    fun toggleHiResOnly() {
        savedState[KEY_HI_RES] = !hiResOnly.value
    }

    fun toggleGrid() {
        savedState[KEY_GRID] = !gridView.value
    }

    fun toggleSelection(id: TrackId) = _selection.update { if (id in it) it - id else it + id }

    fun clearSelection() {
        _selection.value = emptySet()
    }

    /** Elegir listas en la pestaña Listas para borrarlas (mantener presionada una para empezar). */
    val playlistPicker = PlaylistPicker(playlistRepository, { playlists.value.orEmpty() }, viewModelScope)

    fun createPlaylist(name: String, description: String, onCreated: (PlaylistId) -> Unit) {
        if (name.isBlank()) return
        viewModelScope.launch { onCreated(playlistRepository.create(name, description)) }
    }

    /** Lista desde un M3U o CSV elegido en el selector del sistema; null si no se pudo leer. Termina aunque salgas de aquí. */
    suspend fun importPlaylist(uri: String, defaultName: String): PlaylistImportResult? =
        nullOnFault(ErrorCode.PLAYLIST_IMPORT) { withContext(NonCancellable) { transfer.import(uri, defaultName) } }

    private fun <T> Flow<List<T>>.asState(): StateFlow<List<T>?> =
        keepTrying().stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    private companion object {
        const val KEY_TAB = "tab"
        const val KEY_SORT = "sort"
        const val KEY_GRID = "grid"
        const val KEY_HI_RES = "hiRes"
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

/** Listas elegidas en Biblioteca → Listas: se pueden borrar varias de una vez (las canciones siguen en la biblioteca). */
class PlaylistPicker(
    private val repository: PlaylistRepository,
    private val all: () -> List<Playlist>,
    private val scope: CoroutineScope,
) {
    private val _selection = MutableStateFlow<Set<PlaylistId>>(emptySet())
    val selection: StateFlow<Set<PlaylistId>> = _selection.asStateFlow()

    fun toggle(id: PlaylistId) = _selection.update { if (id in it) it - id else it + id }

    fun selectAll() {
        _selection.value = all().mapTo(HashSet()) { it.id }
    }

    fun clear() {
        _selection.value = emptySet()
    }

    /** Borra las elegidas y devuelve lo necesario para deshacer. */
    suspend fun deleteSelected(): List<PlaylistSnapshot> {
        val ids = _selection.value
        _selection.value = emptySet()
        return withContext(NonCancellable) { ids.mapNotNull { repository.delete(it) } }
    }

    fun restore(snapshots: List<PlaylistSnapshot>) {
        scope.launch { snapshots.forEach { repository.restore(it) } }
    }
}
