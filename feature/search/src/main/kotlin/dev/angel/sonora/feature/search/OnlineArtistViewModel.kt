package dev.angel.sonora.feature.search

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.SongFilter
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.OnlineAlbum
import dev.angel.sonora.core.domain.streaming.OnlineBrowser
import dev.angel.sonora.core.domain.streaming.OnlineCatalog
import java.text.Normalizer
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class OnlineArtistState(
    val loading: Boolean = true,
    val failed: Boolean = false,
    val songs: List<RemoteTrack> = emptyList(),
    val albums: List<OnlineAlbum> = emptyList(),
)

/** Un artista de YouTube Music: sus canciones más buscadas y sus álbumes (solo los suyos, no los que lo mencionan). */
@HiltViewModel
class OnlineArtistViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val browser: OnlineBrowser,
    private val catalog: OnlineCatalog,
) : ViewModel() {

    val name: String = savedState.get<String>(ARG_NAME).orEmpty()
    val artworkUrl: String? = savedState.get<String>(ARG_ARTWORK)?.takeIf { it.isNotBlank() }

    private val _state = MutableStateFlow(OnlineArtistState())
    val state: StateFlow<OnlineArtistState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.value = OnlineArtistState()
        viewModelScope.launch {
            _state.value = try {
                coroutineScope {
                    val songs = async { catalog.search(name).bySource[TrackSource.YOUTUBE].orEmpty() }
                    val albums = async { browser.albums(name) }
                    OnlineArtistState(
                        loading = false,
                        songs = SongFilter.remoteSongs(songs.await()).filter { isBy(it.artist) },
                        albums = albums.await().filter { isBy(it.artist) },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
            ) {
                OnlineArtistState(loading = false, failed = true)
            }
        }
    }

    /** "Joji", "Joji, Diplo" y "JOJI" cuentan; "Jojina" no. */
    private fun isBy(artist: String): Boolean {
        val wanted = normalize(name)
        return normalize(artist).split(SEPARATORS).any { it.trim() == wanted }
    }

    private fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD).replace(DIACRITICS, "").lowercase().trim()

    companion object {
        const val ARG_NAME = "name"
        const val ARG_ARTWORK = "artwork"
        private val SEPARATORS = Regex(",|&| y | and | x | feat\\.? | ft\\.? ")
        private val DIACRITICS = Regex("\\p{Mn}+")
    }
}
