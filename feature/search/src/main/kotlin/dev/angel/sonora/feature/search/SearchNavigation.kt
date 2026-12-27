package dev.angel.sonora.feature.search

import android.net.Uri
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.navArgument
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.streaming.OnlineAlbum
import dev.angel.sonora.core.domain.streaming.OnlineArtist
import dev.angel.sonora.core.domain.streaming.WatchedSong
import dev.angel.sonora.core.ui.navigation.openScreen
import dev.angel.sonora.core.ui.navigation.screen

const val SEARCH_ROUTE = "search"

/** Lo escrito en la búsqueda; [SearchViewModel] lo lee y lo guarda con este nombre. */
internal const val QUERY_ARG = "query"
private const val OPTIONS_BASE = "quality-options"
private const val OPTIONS_ROUTE = "$OPTIONS_BASE?" +
    "${QualityOptionsViewModel.ARG_TITLE}={${QualityOptionsViewModel.ARG_TITLE}}&" +
    "${QualityOptionsViewModel.ARG_ARTIST}={${QualityOptionsViewModel.ARG_ARTIST}}&" +
    "${QualityOptionsViewModel.ARG_DURATION}={${QualityOptionsViewModel.ARG_DURATION}}&" +
    "${QualityOptionsViewModel.ARG_URI}={${QualityOptionsViewModel.ARG_URI}}"

private const val ONLINE_ALBUM_BASE = "online-album"
private const val ONLINE_ALBUM_ROUTE = "$ONLINE_ALBUM_BASE?" +
    "${OnlineAlbumViewModel.ARG_URL}={${OnlineAlbumViewModel.ARG_URL}}&" +
    "${OnlineAlbumViewModel.ARG_TITLE}={${OnlineAlbumViewModel.ARG_TITLE}}&" +
    "${OnlineAlbumViewModel.ARG_ARTIST}={${OnlineAlbumViewModel.ARG_ARTIST}}&" +
    "${OnlineAlbumViewModel.ARG_ARTWORK}={${OnlineAlbumViewModel.ARG_ARTWORK}}"
private const val ONLINE_ARTIST_BASE = "online-artist"
private const val ONLINE_ARTIST_ROUTE = "$ONLINE_ARTIST_BASE?" +
    "${OnlineArtistViewModel.ARG_NAME}={${OnlineArtistViewModel.ARG_NAME}}&" +
    "${OnlineArtistViewModel.ARG_ARTWORK}={${OnlineArtistViewModel.ARG_ARTWORK}}&" +
    "${OnlineArtistViewModel.ARG_MIX}={${OnlineArtistViewModel.ARG_MIX}}"

/** Pantallas de búsqueda; [online] abre los álbumes y artistas de YouTube Music. */
class OnlineNavigation(val openAlbum: (OnlineAlbum) -> Unit, val openArtist: (OnlineArtist) -> Unit)

fun NavGraphBuilder.searchScreen(
    onBack: () -> Unit,
    onOpenAlbum: (Long) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenPlaylist: (PlaylistId) -> Unit,
    online: OnlineNavigation,
) {
    screen("$SEARCH_ROUTE?$QUERY_ARG={$QUERY_ARG}", arguments = stringArgs(listOf(QUERY_ARG))) {
        SearchRoute(onBack, onOpenAlbum, onOpenArtist, onOpenPlaylist, online)
    }
    screen(ONLINE_ALBUM_ROUTE, arguments = stringArgs(ONLINE_ALBUM_ARGS)) {
        OnlineAlbumRoute(onBack)
    }
    screen(ONLINE_ARTIST_ROUTE, arguments = stringArgs(ONLINE_ARTIST_ARGS)) {
        OnlineArtistRoute(onBack, online.openAlbum)
    }
    screen(
        OPTIONS_ROUTE,
        arguments = listOf(
            navArgument(QualityOptionsViewModel.ARG_TITLE) { type = NavType.StringType },
            navArgument(QualityOptionsViewModel.ARG_ARTIST) { type = NavType.StringType },
            navArgument(QualityOptionsViewModel.ARG_DURATION) { type = NavType.LongType },
        ) + stringArgs(listOf(QualityOptionsViewModel.ARG_URI)),
    ) {
        QualityOptionsRoute(onBack)
    }
}

/** La búsqueda ya con [text] escrito. */
fun NavController.navigateToSearch(text: String) = openScreen("$SEARCH_ROUTE?$QUERY_ARG=${Uri.encode(text)}")

/** "Buscar mejor versión" / "Opciones de calidad" de una canción. */
fun NavController.navigateToQualityOptions(track: Track) =
    navigateToQualityOptions(WatchedSong(track.title, track.artist, track.durationMs), track.uri)

/** También desde el aviso de "ya está en FLAC", que solo sabe su nombre (sin [uri]). */
fun NavController.navigateToQualityOptions(song: WatchedSong, uri: String = "") = openScreen(
    "$OPTIONS_BASE?${QualityOptionsViewModel.ARG_TITLE}=${Uri.encode(song.title)}&" +
        "${QualityOptionsViewModel.ARG_ARTIST}=${Uri.encode(song.artist)}&${QualityOptionsViewModel.ARG_DURATION}=${song.durationMs}&" +
        "${QualityOptionsViewModel.ARG_URI}=${Uri.encode(uri)}",
)

private val ONLINE_ALBUM_ARGS = listOf(
    OnlineAlbumViewModel.ARG_URL,
    OnlineAlbumViewModel.ARG_TITLE,
    OnlineAlbumViewModel.ARG_ARTIST,
    OnlineAlbumViewModel.ARG_ARTWORK,
)
private val ONLINE_ARTIST_ARGS = listOf(OnlineArtistViewModel.ARG_NAME, OnlineArtistViewModel.ARG_ARTWORK, OnlineArtistViewModel.ARG_MIX)

private fun stringArgs(names: List<String>) = names.map { name ->
    navArgument(name) {
        type = NavType.StringType
        defaultValue = ""
    }
}

fun NavController.navigateToOnlineAlbum(album: OnlineAlbum) = openScreen(
    "$ONLINE_ALBUM_BASE?${OnlineAlbumViewModel.ARG_URL}=${Uri.encode(album.url)}&" +
        "${OnlineAlbumViewModel.ARG_TITLE}=${Uri.encode(album.title)}&" +
        "${OnlineAlbumViewModel.ARG_ARTIST}=${Uri.encode(album.artist)}&" +
        "${OnlineAlbumViewModel.ARG_ARTWORK}=${Uri.encode(album.artworkUrl.orEmpty())}",
)

/** [mix]: desde Acceso rápido, sus canciones con alguna de otro grupo parecido intercalada. */
fun NavController.navigateToOnlineArtist(artist: OnlineArtist, mix: Boolean = false) = openScreen(
    "$ONLINE_ARTIST_BASE?${OnlineArtistViewModel.ARG_NAME}=${Uri.encode(artist.name)}&" +
        "${OnlineArtistViewModel.ARG_ARTWORK}=${Uri.encode(artist.artworkUrl.orEmpty())}&" +
        "${OnlineArtistViewModel.ARG_MIX}=${if (mix) OnlineArtistViewModel.MIX_ON else ""}",
)
