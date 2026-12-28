package dev.angel.sonora.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.OndemandVideo
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.ui.graphics.vector.ImageVector
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.feature.explore.EXPLORE_ROUTE
import dev.angel.sonora.feature.home.HOME_ROUTE
import dev.angel.sonora.feature.library.LIBRARY_ROUTE
import dev.angel.sonora.feature.video.VIDEOS_ROUTE

/**
 * Inicio · Biblioteca · Videos · Explorar: lo tuyo junto a Inicio, y después lo que se descubre en línea. Videos ocupa el
 * lugar de "Sin conexión", que ahora está completa en Biblioteca → Descargas. El orden también decide hacia qué lado se
 * desliza la pantalla al cambiar de pestaña.
 */
internal enum class TopLevel(val route: String, val label: Int, val selected: ImageVector, val unselected: ImageVector) {
    HOME(HOME_ROUTE, R.string.nav_home, Icons.Rounded.Home, Icons.Outlined.Home),
    LIBRARY(LIBRARY_ROUTE, R.string.nav_library, Icons.Rounded.LibraryMusic, Icons.Outlined.LibraryMusic),
    VIDEOS(VIDEOS_ROUTE, R.string.nav_videos, Icons.Rounded.OndemandVideo, Icons.Outlined.OndemandVideo),
    EXPLORE(EXPLORE_ROUTE, R.string.nav_explore, Icons.Rounded.Explore, Icons.Outlined.Explore),
    ;

    companion object {
        /** Las que salen en la barra: sin Videos si se quitó en Ajustes. */
        fun shown(videos: Boolean): List<TopLevel> = entries.filter { videos || it != VIDEOS }
    }
}
