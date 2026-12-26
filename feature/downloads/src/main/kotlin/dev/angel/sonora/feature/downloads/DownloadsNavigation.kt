package dev.angel.sonora.feature.downloads

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import dev.angel.sonora.core.ui.navigation.screen

/** "Sin conexión" (la pestaña), "Descargadas" (su lista) y "Mejorar calidad" (se abre desde Ajustes). */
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
    screen(IMPROVE_QUALITY_ROUTE) {
        ImproveQualityRoute(onBack)
    }
}

fun NavController.navigateToImproveQuality() = navigate(IMPROVE_QUALITY_ROUTE) { launchSingleTop = true }
