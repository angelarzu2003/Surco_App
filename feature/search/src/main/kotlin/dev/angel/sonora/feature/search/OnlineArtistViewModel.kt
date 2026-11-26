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
import dev.angel.sonora.core.domain.streaming.SimilarArtistsSource
import java.text.Normalizer
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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
    private val similar: SimilarArtistsSource,
) : ViewModel() {

    val name: String = savedState.get<String>(ARG_NAME).orEmpty()
    val artworkUrl: String? = savedState.get<String>(ARG_ARTWORK)?.takeIf { it.isNotBlank() }

    /** Abierto desde Acceso rápido: sus canciones con alguna de otro grupo parecido intercalada. */
    private val mix: Boolean = savedState.get<String>(ARG_MIX) == MIX_ON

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
                    val extras = async { if (mix) similarSongs() else emptyList() }
                    val own = SongFilter.remoteSongs(songs.await()).filter { isBy(it.artist) }
                    OnlineArtistState(
                        loading = false,
                        songs = interleave(own, extras.await()),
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

    /**
     * Dos canciones de cada uno de los artistas más parecidos (Last.fm/ListenBrainz). Si falla o no hay red, ninguna:
     * la pantalla sigue con las del artista.
     */
    private suspend fun similarSongs(): List<RemoteTrack> = try {
        coroutineScope {
            similar.similarTo(name, SIMILAR_ARTISTS).map { other ->
                async {
                    SongFilter.remoteSongs(catalog.search(other).bySource[TrackSource.YOUTUBE].orEmpty())
                        .filter { normalize(it.artist).contains(normalize(other)) }
                        .take(PER_SIMILAR)
                }
            }.awaitAll().flatten()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (
        @Suppress("TooGenericExceptionCaught", "SwallowedException") _: Exception,
    ) {
        emptyList()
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
        const val ARG_MIX = "mix"
        const val MIX_ON = "1"
        private const val SIMILAR_ARTISTS = 4
        private const val PER_SIMILAR = 2

        /** Una de otro grupo cada tantas del artista. */
        private const val OWN_BETWEEN = 4

        /** La mayoría del artista: una de otro grupo cada [OWN_BETWEEN]; las que sobran no se agregan al final. */
        internal fun <T> interleave(own: List<T>, extras: List<T>): List<T> {
            if (extras.isEmpty()) return own
            val pending = extras.iterator()
            return buildList {
                own.forEachIndexed { i, song ->
                    add(song)
                    if ((i + 1) % OWN_BETWEEN == 0 && pending.hasNext()) add(pending.next())
                }
            }
        }
        private val SEPARATORS = Regex(",|&| y | and | x | feat\\.? | ft\\.? ")
        private val DIACRITICS = Regex("\\p{Mn}+")
    }
}
