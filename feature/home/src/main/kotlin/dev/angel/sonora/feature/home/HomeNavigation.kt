package dev.angel.sonora.feature.home

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.navArgument
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.ui.navigation.screen
import dev.angel.sonora.feature.home.recap.RecapRoute
import dev.angel.sonora.feature.home.recap.YearStory
import dev.angel.sonora.feature.home.recap.YearStoryRoute
import dev.angel.sonora.feature.home.recap.YearStoryViewModel.Companion.YEAR_ARG
import java.time.LocalDate

const val HOME_ROUTE = "home"
private const val ONBOARDING_ROUTE = "home/onboarding"
private const val RECAP_ROUTE = "home/recap"

/** "Tu año en Surco" va a pantalla completa: la app esconde ahí el mini reproductor y la barra. */
const val YEAR_STORY_ROUTE = "home/recap/anio"

fun NavGraphBuilder.homeScreen(
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPlaylist: (PlaylistId) -> Unit,
    onOpenOnboarding: () -> Unit,
    onOpenRecap: () -> Unit,
    onBack: () -> Unit,
    onOpenYear: (Int) -> Unit = {},
    onOpenPlayer: () -> Unit = {},
    onSearch: (String) -> Unit = {},
    onOpenReport: () -> Unit = {},
) {
    screen(HOME_ROUTE) {
        // En diciembre y enero la tarjeta del resumen invita a "Tu año en Surco" y abre la historia del año.
        val openRecap = {
            val today = LocalDate.now()
            if (YearStory.inSeason(today)) onOpenYear(YearStory.yearFor(today)) else onOpenRecap()
        }
        HomeRoute(
            onOpenSearch,
            onOpenSettings,
            onOpenPlaylist,
            onOpenOnboarding,
            openRecap,
            onOpenPlayer,
            onSearch,
            onOpenReport,
        )
    }
    screen(ONBOARDING_ROUTE) { TasteOnboardingRoute(onBack) }
    screen(RECAP_ROUTE) { RecapRoute(onBack, onOpenYear) }
    screen("$YEAR_STORY_ROUTE/{$YEAR_ARG}", arguments = listOf(navArgument(YEAR_ARG) { type = NavType.IntType })) {
        YearStoryRoute(onBack)
    }
}

/** Elegir gustos: desde la tarjeta de Inicio o desde "Tus datos". */
fun NavController.navigateToTasteOnboarding() = navigate(ONBOARDING_ROUTE) { launchSingleTop = true }

/** Resumen mensual y anual: desde la tarjeta de Inicio. */
fun NavController.navigateToRecap() = navigate(RECAP_ROUTE) { launchSingleTop = true }

/** "Tu año en Surco" de [year]: desde Inicio (diciembre y enero) o desde el resumen. */
fun NavController.navigateToYearStory(year: Int) = navigate("$YEAR_STORY_ROUTE/$year") { launchSingleTop = true }
