package dev.angel.sonora.feature.search

import android.net.Uri
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.navArgument
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.ui.navigation.screen

const val SEARCH_ROUTE = "search"
private const val OPTIONS_BASE = "quality-options"
private const val OPTIONS_ROUTE = "$OPTIONS_BASE?" +
    "${QualityOptionsViewModel.ARG_TITLE}={${QualityOptionsViewModel.ARG_TITLE}}&" +
    "${QualityOptionsViewModel.ARG_ARTIST}={${QualityOptionsViewModel.ARG_ARTIST}}&" +
    "${QualityOptionsViewModel.ARG_DURATION}={${QualityOptionsViewModel.ARG_DURATION}}"

fun NavGraphBuilder.searchScreen(
    onBack: () -> Unit,
    onOpenAlbum: (Long) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenPlaylist: (PlaylistId) -> Unit,
) {
    screen(SEARCH_ROUTE) {
        SearchRoute(onBack, onOpenAlbum, onOpenArtist, onOpenPlaylist)
    }
    screen(
        OPTIONS_ROUTE,
        arguments = listOf(
            navArgument(QualityOptionsViewModel.ARG_TITLE) { type = NavType.StringType },
            navArgument(QualityOptionsViewModel.ARG_ARTIST) { type = NavType.StringType },
            navArgument(QualityOptionsViewModel.ARG_DURATION) { type = NavType.LongType },
        ),
    ) {
        QualityOptionsRoute(onBack)
    }
}

/** "Buscar mejor versión" / "Opciones de calidad" de una canción. */
fun NavController.navigateToQualityOptions(track: Track) = navigate(
    "$OPTIONS_BASE?${QualityOptionsViewModel.ARG_TITLE}=${Uri.encode(track.title)}&" +
        "${QualityOptionsViewModel.ARG_ARTIST}=${Uri.encode(track.artist)}&${QualityOptionsViewModel.ARG_DURATION}=${track.durationMs}",
)
