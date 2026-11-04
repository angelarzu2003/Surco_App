package dev.angel.sonora.feature.home

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.QuickAccessTarget
import dev.angel.sonora.core.ui.navigation.screen
import dev.angel.sonora.feature.home.recap.RecapRoute

const val HOME_ROUTE = "home"
private const val ONBOARDING_ROUTE = "home/onboarding"
private const val RECAP_ROUTE = "home/recap"

fun NavGraphBuilder.homeScreen(
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPlaylist: (PlaylistId) -> Unit,
    onOpenOnboarding: () -> Unit,
    onOpenRecap: () -> Unit,
    onBack: () -> Unit,
    onOpenVideos: () -> Unit = {},
    onOpenQuickAccess: (QuickAccessTarget) -> Unit = {},
) {
    screen(HOME_ROUTE) {
        HomeRoute(onOpenSearch, onOpenSettings, onOpenPlaylist, onOpenOnboarding, onOpenRecap, onOpenVideos, onOpenQuickAccess)
    }
    screen(ONBOARDING_ROUTE) { TasteOnboardingRoute(onBack) }
    screen(RECAP_ROUTE) { RecapRoute(onBack) }
}

/** Elegir gustos: desde la tarjeta de Inicio o desde "Tus datos". */
fun NavController.navigateToTasteOnboarding() = navigate(ONBOARDING_ROUTE) { launchSingleTop = true }

/** Resumen mensual y anual: desde la tarjeta de Inicio. */
fun NavController.navigateToRecap() = navigate(RECAP_ROUTE) { launchSingleTop = true }
