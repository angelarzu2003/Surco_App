package dev.angel.sonora.feature.playlists

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.navArgument
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.ui.navigation.openScreen
import dev.angel.sonora.core.ui.navigation.screen

internal const val PLAYLIST_ID_ARG = "playlistId"
private const val PLAYLIST_ROUTE = "playlist/{$PLAYLIST_ID_ARG}"

fun NavController.navigateToPlaylist(id: PlaylistId) = openScreen("playlist/${id.value}")

fun NavGraphBuilder.playlistScreen(onBack: () -> Unit) {
    screen(
        route = PLAYLIST_ROUTE,
        arguments = listOf(navArgument(PLAYLIST_ID_ARG) { type = NavType.LongType }),
    ) {
        PlaylistDetailRoute(onBack = onBack)
    }
}
