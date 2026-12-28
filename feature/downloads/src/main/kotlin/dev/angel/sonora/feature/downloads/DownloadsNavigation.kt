package dev.angel.sonora.feature.downloads

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import dev.angel.sonora.core.ui.navigation.screen

/** "Descargadas" (la lista de Biblioteca → Descargas, [OfflineRoute]) y "Mejorar calidad" (se abre desde Ajustes). */
fun NavGraphBuilder.downloadsScreens(onBack: () -> Unit) {
    screen(DOWNLOADED_LIST_ROUTE) {
        DownloadsRoute(onBack)
    }
    screen(IMPROVE_QUALITY_ROUTE) {
        ImproveQualityRoute(onBack)
    }
}

fun NavController.navigateToImproveQuality() = navigate(IMPROVE_QUALITY_ROUTE) { launchSingleTop = true }
