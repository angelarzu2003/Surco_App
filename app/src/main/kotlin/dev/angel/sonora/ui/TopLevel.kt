package dev.angel.sonora.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.ui.graphics.vector.ImageVector
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.feature.downloads.DOWNLOADS_ROUTE
import dev.angel.sonora.feature.explore.EXPLORE_ROUTE
import dev.angel.sonora.feature.home.HOME_ROUTE
import dev.angel.sonora.feature.library.LIBRARY_ROUTE

/**
 * Inicio · Biblioteca · Sin conexión · Explorar: lo tuyo (lo del teléfono y lo descargado) junto a Inicio, y después lo
 * que se descubre en línea. Antes era Inicio · Explorar · Biblioteca · Sin conexión, como en el plan. El orden también
 * decide hacia qué lado se desliza la pantalla al cambiar de pestaña.
 */
internal enum class TopLevel(val route: String, val label: Int, val selected: ImageVector, val unselected: ImageVector) {
    HOME(HOME_ROUTE, R.string.nav_home, Icons.Rounded.Home, Icons.Outlined.Home),
    LIBRARY(LIBRARY_ROUTE, R.string.nav_library, Icons.Rounded.LibraryMusic, Icons.Outlined.LibraryMusic),
    DOWNLOADS(DOWNLOADS_ROUTE, R.string.nav_downloads, Icons.Rounded.DownloadForOffline, Icons.Outlined.DownloadForOffline),
    EXPLORE(EXPLORE_ROUTE, R.string.nav_explore, Icons.Rounded.Explore, Icons.Outlined.Explore),
}
