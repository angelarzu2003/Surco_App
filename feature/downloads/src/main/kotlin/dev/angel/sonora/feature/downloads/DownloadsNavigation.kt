package dev.angel.sonora.feature.downloads

import androidx.navigation.NavGraphBuilder
import dev.angel.sonora.core.ui.navigation.screen

/** "Sin conexión" (la pestaña) y "Descargadas" (su lista). */
fun NavGraphBuilder.downloadsScreen(
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDownloaded: () -> Unit,
    onOpenVideos: () -> Unit,
    onBack: () -> Unit,
) {
    screen(DOWNLOADS_ROUTE) {
        OfflineRoute(onOpenSearch, onOpenSettings, onOpenDownloads = onOpenDownloaded, onOpenVideos = onOpenVideos)
    }
    screen(DOWNLOADED_LIST_ROUTE) {
        DownloadsRoute(onBack)
    }
}
