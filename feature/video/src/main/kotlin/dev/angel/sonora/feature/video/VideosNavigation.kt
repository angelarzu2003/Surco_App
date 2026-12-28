package dev.angel.sonora.feature.video

import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import dev.angel.sonora.core.ui.navigation.openScreen
import dev.angel.sonora.core.ui.navigation.screen

/** La pestaña Videos. */
const val VIDEOS_ROUTE = "videos"
private const val VIDEO_HISTORY_ROUTE = "videos/history"
private const val DOWNLOADED_VIDEOS_ROUTE = "videos/downloaded"

fun NavController.navigateToDownloadedVideos() = openScreen(DOWNLOADED_VIDEOS_ROUTE)

/** La pestaña, su historial y los videos descargados. El video se ve en su propia pantalla ([VideoActivity]). */
fun NavGraphBuilder.videosScreens(navController: NavController, onOpenSettings: () -> Unit, onBack: () -> Unit) {
    screen(VIDEOS_ROUTE) {
        VideosRoute(onOpenSettings, onOpenHistory = { navController.openScreen(VIDEO_HISTORY_ROUTE) })
    }
    screen(VIDEO_HISTORY_ROUTE) {
        VideoHistoryRoute(onBack, onOpenDownloaded = navController::navigateToDownloadedVideos)
    }
    screen(DOWNLOADED_VIDEOS_ROUTE) {
        val viewModel: DownloadedVideosViewModel = hiltViewModel()
        val session = hiltViewModel<VideoSessionViewModel>().session
        val videos by viewModel.videos.collectAsStateWithLifecycle()
        val context = LocalContext.current
        DownloadedVideosScreen(
            videos = videos,
            onOpen = {
                session.openDownloaded(it)
                VideoActivity.open(context)
            },
            onDelete = viewModel::delete,
            onBack = onBack,
        )
    }
}
