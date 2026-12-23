package dev.angel.sonora.feature.explore

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.navArgument
import dev.angel.sonora.core.domain.model.ExploreGenre
import dev.angel.sonora.core.ui.navigation.openScreen
import dev.angel.sonora.core.ui.navigation.screen

const val EXPLORE_ROUTE = "explore"
private const val GENRE_ROUTE = "explore/genre/{${ExploreViewModel.ARG_GENRE}}"

fun NavGraphBuilder.exploreScreens(
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenGenre: (ExploreGenre) -> Unit,
    onBack: () -> Unit,
) {
    screen(EXPLORE_ROUTE) {
        ExploreRoute(onOpenSearch = onOpenSearch, onOpenSettings = onOpenSettings, onOpenGenre = onOpenGenre, onBack = null)
    }
    screen(GENRE_ROUTE, arguments = listOf(navArgument(ExploreViewModel.ARG_GENRE) { type = NavType.StringType })) {
        ExploreRoute(onOpenSearch = onOpenSearch, onOpenSettings = onOpenSettings, onOpenGenre = onOpenGenre, onBack = onBack)
    }
}

fun NavController.navigateToGenre(genre: ExploreGenre) = openScreen("explore/genre/${genre.name}")
