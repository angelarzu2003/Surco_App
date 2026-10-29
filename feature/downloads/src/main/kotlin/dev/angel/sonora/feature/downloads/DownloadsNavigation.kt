package dev.angel.sonora.feature.downloads

import androidx.navigation.NavGraphBuilder
import dev.angel.sonora.core.ui.navigation.screen

fun NavGraphBuilder.downloadsScreen(onOpenSearch: () -> Unit, onOpenSettings: () -> Unit) {
    screen(DOWNLOADS_ROUTE) {
        DownloadsRoute(onOpenSearch, onOpenSettings)
    }
}
