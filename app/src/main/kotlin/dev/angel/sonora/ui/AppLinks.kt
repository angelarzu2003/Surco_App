package dev.angel.sonora.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavHostController
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.SharedMusic
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.VideoLinks
import dev.angel.sonora.core.domain.streaming.OnlineArtist
import dev.angel.sonora.core.domain.streaming.QualityImprover
import dev.angel.sonora.core.domain.streaming.WatchedSong
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalMessenger
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.actions.LocalVideosEnabled
import dev.angel.sonora.feature.downloads.navigateToImproveQuality
import dev.angel.sonora.feature.library.CollectionType
import dev.angel.sonora.feature.library.navigateToAlbum
import dev.angel.sonora.feature.library.navigateToArtist
import dev.angel.sonora.feature.library.navigateToCollection
import dev.angel.sonora.feature.playlists.navigateToPlaylist
import dev.angel.sonora.feature.search.SEARCH_ROUTE
import dev.angel.sonora.feature.search.navigateToOnlineArtist
import dev.angel.sonora.feature.search.navigateToQualityOptions
import dev.angel.sonora.feature.video.VideoActivity

/** Saltos desde el reproductor o una hoja: el reproductor grande baja antes, para que se vea lo que se abrió. */
@Stable
internal class AppLinks(private val navController: NavHostController, private val collapsePlayer: () -> Unit) {
    fun album(id: Long) = open { navigateToAlbum(id) }

    fun artist(name: String) = open { navigateToArtist(name) }

    fun onlineArtist(name: String) = open { navigateToOnlineArtist(OnlineArtist("", name)) }

    fun playlist(id: PlaylistId) = open { navigateToPlaylist(id) }

    fun liked() = open { navigateToCollection(CollectionType.LIKED) }

    fun search() = open { navigate(SEARCH_ROUTE) { launchSingleTop = true } }

    fun qualityOptions(track: Track) = open { navigateToQualityOptions(track) }

    fun qualityOptions(song: WatchedSong) = open { navigateToQualityOptions(song) }

    fun improveQuality() = open { navigateToImproveQuality() }

    private inline fun open(navigate: NavHostController.() -> Unit) {
        collapsePlayer()
        navController.navigate()
    }
}

/** Lo que llega de otra app (o de un aviso de Surco): una canción suena, un video se ve y una lista se importa. */
@Composable
internal fun SharedTextHandler(sharedText: String?, sheets: AppSheets, links: AppLinks, onHandled: () -> Unit) {
    val context = LocalContext.current
    val actions = LocalTrackActions.current
    val messenger = LocalMessenger.current
    val videosEnabled = LocalVideosEnabled.current
    val sharedSong: SharedSongViewModel = hiltViewModel()
    val songMissing = stringResource(R.string.share_song_missing)
    LaunchedEffect(sharedText) {
        if (sharedText == null) return@LaunchedEffect
        // Una sola canción (compartida desde otro Surco o desde YouTube Music) suena ya; varias son una lista.
        val song = SharedMusic.parse(sharedText)?.songs?.singleOrNull()
        // Con los videos activados, un enlace a un video (no a una lista ni de YouTube Music) se abre en el
        // reproductor de videos.
        val videoId = VideoLinks.videoId(sharedText)
            ?.takeIf { videosEnabled && "list=" !in sharedText && MUSIC_HOST !in sharedText }
        val inFlac = WatchedSong.parse(sharedText)
        when {
            // Los avisos de "Mejorar calidad".
            sharedText == QualityImprover.LINK -> links.improveQuality()

            // El aviso de "ya está en FLAC".
            inFlac != null -> links.qualityOptions(inFlac)

            videoId != null -> VideoActivity.open(context, videoId)

            song != null -> sharedSong.open(
                song,
                onReady = { actions.playAsRadio(it) },
                onMissing = { messenger.show(songMissing) },
            )

            else -> sheets.linkImport = sharedText
        }
        onHandled()
    }
    sheets.linkImport?.let { link ->
        LinkImportSheet(
            initialLink = link.ifBlank { null },
            onDismiss = { sheets.linkImport = null },
            onOpenPlaylist = links::playlist,
        )
    }
}

/** Los enlaces de YouTube Music son canciones (se escuchan), no videos. */
private const val MUSIC_HOST = "music.youtube.com"
