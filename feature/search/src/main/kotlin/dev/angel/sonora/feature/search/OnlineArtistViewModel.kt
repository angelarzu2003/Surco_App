package dev.angel.sonora.feature.search

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.screenScope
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class OnlineArtistState(
    val loading: Boolean = true,
    val failed: Boolean = false,
    val songs: List<RemoteTrack> = emptyList(),
    val albums: List<OnlineAlbum> = emptyList(),
    /** Todas sus canciones juntas: las más buscadas y las de cada álbum, sin repetir (pestaña "Canciones"). */
    val allSongs: List<RemoteTrack> = emptyList(),
    /** Todavía se están leyendo sus álbumes para [allSongs]. */
    val loadingAll: Boolean = false,
    /** Su foto cuando no llegó una al abrir (desde Acceso rápido o el nombre de una canción). */
    val photo: String? = null,
)

/** Un artista de YouTube Music: sus canciones más buscadas y sus álbumes (solo los suyos, no los que lo mencionan). */
@HiltViewModel
class OnlineArtistViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val browser: OnlineBrowser,
    private val catalog: OnlineCatalog,
    private val similar: SimilarArtistsSource,
) : ViewModel(screenScope()) {

    val name: String = savedState.get<String>(ARG_NAME).orEmpty()
    val artworkUrl: String? = savedState.get<String>(ARG_ARTWORK)?.takeIf { it.isNotBlank() }

    /** Abierto desde Acceso rápido: sus canciones con alguna de otro grupo parecido intercalada. */
    val mix: Boolean = savedState.get<String>(ARG_MIX) == MIX_ON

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
                    // Cada parte con su límite: con la red lenta (o un pedido que no contesta) la pantalla se quedaba
                    // cargando para siempre, porque esperaba a todas antes de mostrar algo (Nirvana, 2.0.96).
                    val albums = async { withTimeoutOrNull(ALBUMS_TIMEOUT_MS) { artistAlbums() }.orEmpty() }
                    val extras = async { if (mix) withTimeoutOrNull(EXTRAS_TIMEOUT_MS) { similarSongs() }.orEmpty() else emptyList() }
                    val photo = async { if (artworkUrl == null) withTimeoutOrNull(PHOTO_TIMEOUT_MS) { artistPhoto() } else null }
                    val own = withTimeoutOrNull(SONGS_TIMEOUT_MS) { ownSongs() }.orEmpty()
                    // Sus canciones se ven ya; los álbumes y la foto llegan después.
                    if (own.isNotEmpty() && !albums.isCompleted) {
                        _state.value = OnlineArtistState(
                            loading = false,
                            songs = own.distinctBy { it.sourceId },
                            allSongs = own.distinctBy { it.sourceId },
                            loadingAll = !mix,
                            photo = own.firstNotNullOfOrNull { it.artworkUrl },
                        )
                    }
                    val found = albums.await().filter { isBy(it.artist) }
                    // Sin canciones ni álbumes la pantalla quedaba en blanco: se avisa y se puede reintentar.
                    if (own.isEmpty() && found.isEmpty()) {
                        OnlineArtistState(loading = false, failed = true)
                    } else {
                        OnlineArtistState(
                            loading = false,
                            songs = interleave(own, extras.await()).distinctBy { it.sourceId },
                            albums = found,
                            allSongs = own.distinctBy { it.sourceId },
                            loadingAll = !mix && found.isNotEmpty(),
                            // La de su canal; si no hay, la de su primer álbum o su primera canción (nunca en blanco).
                            photo = photo.await() ?: found.firstNotNullOfOrNull { it.artworkUrl }
                                ?: own.firstNotNullOfOrNull { it.artworkUrl },
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                Faults.note(ErrorCode.SEARCH_ARTIST, e)
                OnlineArtistState(loading = false, failed = true)
            }
            val loaded = _state.value
            if (loaded.loadingAll) loadAllSongs(loaded.allSongs, loaded.albums)
        }
    }

    /**
     * "Canciones": a las más buscadas se suman las de cada álbum (de [ALBUM_READS] en [ALBUM_READS]), en el orden de
     * los álbumes y sin repetir. Se van mostrando mientras llegan; un álbum que no carga se salta.
     */
    private suspend fun loadAllSongs(own: List<RemoteTrack>, albums: List<OnlineAlbum>) {
        // Por nombre y también por id: la misma canción puede venir con otro título en un álbum ("New Walk" y "New
        // Walk(Music Box)" con el mismo id), y un id repetido cerraba la app (la lista lo usa de clave; 15/12).
        val seen = own.mapTo(HashSet()) { sameSongKey(it.title, it.artist) }
        val ids = own.mapTo(HashSet()) { it.sourceId }
        var all = own
        albums.take(MAX_ALBUMS).chunked(ALBUM_READS).forEach { group ->
            val tracks = coroutineScope { group.map { album -> async { albumSongs(album) } }.awaitAll() }.flatten()
            val fresh = tracks.filter { ids.add(it.sourceId) && seen.add(sameSongKey(it.title, it.artist)) }
            all = all + fresh
            _state.value = _state.value.copy(allSongs = all)
        }
        _state.value = _state.value.copy(loadingAll = false)
    }

    private suspend fun albumSongs(album: OnlineAlbum): List<RemoteTrack> = try {
        SongFilter.remoteSongs(browser.album(album.url).tracks)
    } catch (e: CancellationException) {
        throw e
    } catch (
        @Suppress("TooGenericExceptionCaught") e: Exception,
    ) {
        Faults.note(ErrorCode.SEARCH_ARTIST, e)
        emptyList()
    }

    /**
     * Sus canciones en YouTube. La primera búsqueda al abrir la app a veces vuelve vacía (en la prueba del 28/11 Kungs,
     * Two Feet y Swingrowers salieron en blanco y al volver a entrar sí cargaron): vacía o con error, se reintenta.
     */
    private suspend fun ownSongs(): List<RemoteTrack> {
        repeat(ATTEMPTS) { attempt ->
            if (attempt > 0) delay(RETRY_DELAY_MS * attempt)
            val songs = try {
                SongFilter.remoteSongs(catalog.searchOnly(TrackSource.YOUTUBE, name)).filter { isBy(it.artist) }
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                Faults.note(ErrorCode.SEARCH_ARTIST, e)
                emptyList()
            }
            if (songs.isNotEmpty()) return songs
        }
        return emptyList()
    }

    /** Sus álbumes; si YouTube Music no los da, ninguno: antes la página entera salía con error, con canciones y todo. */
    private suspend fun artistAlbums(): List<OnlineAlbum> = try {
        browser.albums(name)
    } catch (e: CancellationException) {
        throw e
    } catch (
        @Suppress("TooGenericExceptionCaught") e: Exception,
    ) {
        Faults.note(ErrorCode.SEARCH_ARTIST, e, "álbumes")
        emptyList()
    }

    /** La foto de su canal en YouTube Music; null si no se encuentra (o sin red). */
    private suspend fun artistPhoto(): String? = runCatching { browser.artists(name).firstOrNull { isBy(it.name) }?.artworkUrl }
        .onFailure {
            if (it is CancellationException) throw it
            Faults.note(ErrorCode.SEARCH_ARTIST, it, "foto")
        }
        .getOrNull()

    /**
     * Dos canciones de cada uno de los artistas más parecidos (ListenBrainz o Deezer). Si falla o no hay red, ninguna:
     * la pantalla sigue con las del artista.
     */
    private suspend fun similarSongs(): List<RemoteTrack> = try {
        coroutineScope {
            similar.similarTo(name, SIMILAR_ARTISTS).map { other ->
                async {
                    SongFilter.remoteSongs(catalog.searchOnly(TrackSource.YOUTUBE, other))
                        .filter { normalize(it.artist).contains(normalize(other)) }
                        .take(PER_SIMILAR)
                }
            }.awaitAll().flatten()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (
        @Suppress("TooGenericExceptionCaught") e: Exception,
    ) {
        Faults.note(ErrorCode.SEARCH_ARTIST, e)
        emptyList()
    }

    /**
     * "Joji", "Joji, Diplo" y "JOJI" cuentan; "Jojina" no. También cuenta si trae todas las palabras del nombre aunque
     * YouTube lo escriba con otros signos: "Axwell /\ Ingrosso" es "Axwell Λ Ingrosso" (antes solo salía 1 canción).
     */
    private fun isBy(artist: String): Boolean {
        val wanted = normalize(name)
        if (normalize(artist).split(SEPARATORS).any { it.trim() == wanted }) return true
        val words = words(wanted)
        return words.isNotEmpty() && words(normalize(artist)).containsAll(words)
    }

    private fun words(text: String): Set<String> = text.split(NOT_WORD).filter { it.isNotEmpty() }.toSet()

    private fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD).replace(DIACRITICS, "").lowercase().trim()

    companion object {
        const val ARG_NAME = "name"
        const val ARG_ARTWORK = "artwork"
        const val ARG_MIX = "mix"
        const val MIX_ON = "1"
        private const val SIMILAR_ARTISTS = 4
        private const val PER_SIMILAR = 2
        private const val ATTEMPTS = 3
        private const val MAX_ALBUMS = 30
        private const val ALBUM_READS = 4
        private const val RETRY_DELAY_MS = 1_500L

        /** Límites de cada parte de la pantalla (corren a la vez: lo más que se espera es [SONGS_TIMEOUT_MS]). */
        private const val SONGS_TIMEOUT_MS = 20_000L
        private const val ALBUMS_TIMEOUT_MS = 20_000L
        private const val EXTRAS_TIMEOUT_MS = 10_000L
        private const val PHOTO_TIMEOUT_MS = 10_000L
        private val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")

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
