package dev.angel.sonora.ui

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import dev.angel.sonora.BuildConfig
import dev.angel.sonora.core.ui.navigation.BackOnce
import dev.angel.sonora.core.ui.navigation.SCREEN_FADE_MS
import dev.angel.sonora.core.ui.navigation.openScreen
import dev.angel.sonora.core.ui.performance.LocalEcoMode
import dev.angel.sonora.feature.downloads.DOWNLOADED_LIST_ROUTE
import dev.angel.sonora.feature.downloads.OfflineRoute
import dev.angel.sonora.feature.downloads.downloadsScreens
import dev.angel.sonora.feature.downloads.navigateToImproveQuality
import dev.angel.sonora.feature.explore.exploreScreens
import dev.angel.sonora.feature.explore.navigateToGenre
import dev.angel.sonora.feature.home.HOME_ROUTE
import dev.angel.sonora.feature.home.homeScreen
import dev.angel.sonora.feature.home.navigateToRecap
import dev.angel.sonora.feature.home.navigateToTasteOnboarding
import dev.angel.sonora.feature.home.navigateToYearStory
import dev.angel.sonora.feature.library.libraryScreens
import dev.angel.sonora.feature.library.navigateToAlbum
import dev.angel.sonora.feature.library.navigateToArtist
import dev.angel.sonora.feature.library.navigateToCollection
import dev.angel.sonora.feature.playlists.navigateToPlaylist
import dev.angel.sonora.feature.playlists.playlistScreen
import dev.angel.sonora.feature.report.navigateToReport
import dev.angel.sonora.feature.report.reportScreen
import dev.angel.sonora.feature.search.OnlineNavigation
import dev.angel.sonora.feature.search.SEARCH_ROUTE
import dev.angel.sonora.feature.search.navigateToOnlineAlbum
import dev.angel.sonora.feature.search.navigateToOnlineArtist
import dev.angel.sonora.feature.search.navigateToSearch
import dev.angel.sonora.feature.search.searchScreen
import dev.angel.sonora.feature.settings.SETTINGS_ROUTE
import dev.angel.sonora.feature.settings.navigateToEqualizer
import dev.angel.sonora.feature.settings.navigateToFoldersSettings
import dev.angel.sonora.feature.settings.navigateToHeadphones
import dev.angel.sonora.feature.settings.navigateToIaAlgorithm
import dev.angel.sonora.feature.settings.navigateToPrivacy
import dev.angel.sonora.feature.settings.navigateToServiceStatus
import dev.angel.sonora.feature.settings.navigateToYourData
import dev.angel.sonora.feature.settings.settingsScreens
import dev.angel.sonora.feature.video.navigateToDownloadedVideos
import dev.angel.sonora.feature.video.videosScreens
import kotlin.math.sign
import kotlinx.coroutines.flow.map

/** Todas las pantallas y cómo se pasa de una a otra. */
@Composable
internal fun SonoraNavHost(
    navController: NavHostController,
    modifier: Modifier,
    onImportLink: () -> Unit,
    onImportFile: (String) -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenWhatsNew: () -> Unit,
    onOpenChanges: () -> Unit,
) {
    val back = remember(navController) { BackOnce(navController) }
    val openSearch: () -> Unit = { navController.navigate(SEARCH_ROUTE) { launchSingleTop = true } }
    val openSettings: () -> Unit = { navController.navigate(SETTINGS_ROUTE) { launchSingleTop = true } }
    val eco = LocalEcoMode.current

    NavHost(
        navController = navController,
        startDestination = HOME_ROUTE,
        modifier = modifier,
        // Modo Eco: las pantallas cambian al instante, sin dibujar dos a la vez durante la transición.
        enterTransition = { if (eco) EnterTransition.None else screenEnter(tabDirection()) },
        exitTransition = { if (eco) ExitTransition.None else screenExit(tabDirection()) },
        popEnterTransition = { if (eco) EnterTransition.None else slideInHorizontally(screenMotion()) { -it / BEHIND_SLIDE } },
        popExitTransition = { if (eco) ExitTransition.None else slideOutHorizontally(screenMotion()) { it / PUSH_SLIDE } },
    ) {
        homeScreen(
            onOpenSearch = openSearch,
            onOpenSettings = openSettings,
            onOpenPlaylist = navController::navigateToPlaylist,
            onOpenOnboarding = navController::navigateToTasteOnboarding,
            onOpenRecap = navController::navigateToRecap,
            onOpenYear = navController::navigateToYearStory,
            onOpenPlayer = onOpenPlayer,
            onBack = back,
            onSearch = navController::navigateToSearch,
            onOpenReport = navController::navigateToReport,
        )
        exploreScreens(
            onOpenSearch = openSearch,
            onOpenSettings = openSettings,
            onOpenGenre = navController::navigateToGenre,
            onBack = back,
        )
        videosScreens(navController, onOpenSettings = openSettings, onBack = back)
        downloadsScreens(onBack = back)
        libraryScreens(
            onOpenSearch = openSearch,
            onOpenSettings = openSettings,
            onOpenPlaylist = navController::navigateToPlaylist,
            onOpenCollection = navController::navigateToCollection,
            onImportLink = onImportLink,
            onImportFile = onImportFile,
            onBack = back,
            onChooseFolders = navController::navigateToFoldersSettings,
            downloads = {
                OfflineRoute(
                    onOpenDownloads = { navController.openScreen(DOWNLOADED_LIST_ROUTE) },
                    onOpenVideos = navController::navigateToDownloadedVideos,
                )
            },
        )
        searchScreen(
            onBack = back,
            onOpenAlbum = navController::navigateToAlbum,
            onOpenArtist = navController::navigateToArtist,
            onOpenPlaylist = navController::navigateToPlaylist,
            online = OnlineNavigation(navController::navigateToOnlineAlbum, navController::navigateToOnlineArtist),
        )
        playlistScreen(onBack = back)
        settingsScreens(
            onBack = back,
            onOpenServiceStatus = navController::navigateToServiceStatus,
            onOpenEqualizer = navController::navigateToEqualizer,
            onOpenHeadphones = navController::navigateToHeadphones,
            onOpenYourData = navController::navigateToYourData,
            onChangeTaste = navController::navigateToTasteOnboarding,
            onOpenFolders = navController::navigateToFoldersSettings,
            onOpenImproveQuality = navController::navigateToImproveQuality,
            onOpenPrivacy = navController::navigateToPrivacy,
            onOpenReport = navController::navigateToReport,
            onOpenIa = navController::navigateToIaAlgorithm,
            onOpenWhatsNew = onOpenWhatsNew,
            onOpenChanges = onOpenChanges.takeIf { BuildConfig.HAS_NOTES },
            onImport = { onImportFile("") },
        )
        reportScreen(onBack = back)
    }
}

/** Entre dos pestañas: 1 si la nueva está a la derecha, -1 a la izquierda; null si una es subpantalla. */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.tabDirection(): Int? {
    val routes = TopLevel.entries.map { it.route }
    val from = routes.indexOf(initialState.destination.route)
    val to = routes.indexOf(targetState.destination.route)
    return if (from >= 0 && to >= 0 && from != to) (to - from).sign else null
}

private fun <T> screenMotion() = tween<T>(SCREEN_ANIMATION_MS, easing = FastOutSlowInEasing)

/**
 * Otra pestaña entra desde su lado; una subpantalla, desde la derecha. Aquí solo va el deslizamiento: el desvanecido
 * lo pone cada destino (`screen` en core/ui) sin capa aparte.
 */
private fun screenEnter(direction: Int?): EnterTransition = slideInHorizontally(screenMotion()) { width ->
    if (direction != null) width / TAB_SLIDE * direction else width / PUSH_SLIDE
}

/** La pestaña anterior sale hacia el lado contrario; bajo una subpantalla, se corre un poco a la izquierda. */
private fun screenExit(direction: Int?): ExitTransition = slideOutHorizontally(screenMotion()) { width ->
    if (direction != null) -width / TAB_SLIDE * direction else -width / BEHIND_SLIDE
}

internal const val SCREEN_ANIMATION_MS = SCREEN_FADE_MS

/** Fracción del ancho que se desliza: entre pestañas, al abrir una subpantalla y la que queda detrás. */
private const val TAB_SLIDE = 5
private const val PUSH_SLIDE = 4
private const val BEHIND_SLIDE = 8
