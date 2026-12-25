package dev.angel.sonora.feature.settings

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import dev.angel.sonora.core.ui.navigation.screen

const val SETTINGS_ROUTE = "settings"
private const val SERVICE_STATUS_ROUTE = "settings/service-status"
private const val EQUALIZER_ROUTE = "settings/equalizer"
private const val YOUR_DATA_ROUTE = "settings/your-data"
private const val LICENSES_ROUTE = "settings/licenses"
private const val FOLDERS_ROUTE = "settings/folders"
private const val PRIVACY_ROUTE = "settings/privacy"
private const val HEADPHONES_ROUTE = "settings/headphones"
private const val IA_ROUTE = "settings/ia"

fun NavGraphBuilder.settingsScreens(
    onBack: () -> Unit,
    onOpenServiceStatus: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenHeadphones: () -> Unit,
    onOpenYourData: () -> Unit,
    onOpenLicenses: () -> Unit,
    onChangeTaste: () -> Unit,
    onOpenFolders: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenReport: () -> Unit,
    onOpenIa: () -> Unit,
    onOpenWhatsNew: () -> Unit,
    onOpenChanges: (() -> Unit)?,
    onImport: () -> Unit,
) {
    screen(SETTINGS_ROUTE) {
        SettingsRoute(
            onBack,
            onOpenServiceStatus,
            onOpenEqualizer,
            onOpenHeadphones,
            onOpenYourData,
            onOpenLicenses,
            onOpenFolders,
            onOpenPrivacy,
            onOpenReport,
            onOpenIa,
            onOpenWhatsNew,
            onOpenChanges,
        )
    }
    screen(IA_ROUTE) { IaAlgorithmRoute(onBack) }
    screen(FOLDERS_ROUTE) { FoldersSettingsRoute(onBack) }
    screen(LICENSES_ROUTE) { LicensesRoute(onBack) }
    screen(PRIVACY_ROUTE) { PrivacyRoute(onBack) }
    screen(SERVICE_STATUS_ROUTE) { ServiceStatusRoute(onBack, onOpenReport) }
    screen(EQUALIZER_ROUTE) { EqualizerRoute(onBack) }
    screen(HEADPHONES_ROUTE) { HeadphonesRoute(onBack) }
    screen(YOUR_DATA_ROUTE) { YourDataRoute(onBack, onChangeTaste, onImport) }
}

fun NavController.navigateToEqualizer() = navigate(EQUALIZER_ROUTE) { launchSingleTop = true }

fun NavController.navigateToHeadphones() = navigate(HEADPHONES_ROUTE) { launchSingleTop = true }

fun NavController.navigateToServiceStatus() = navigate(SERVICE_STATUS_ROUTE) { launchSingleTop = true }

fun NavController.navigateToYourData() = navigate(YOUR_DATA_ROUTE) { launchSingleTop = true }

fun NavController.navigateToFoldersSettings() = navigate(FOLDERS_ROUTE) { launchSingleTop = true }

fun NavController.navigateToLicenses() = navigate(LICENSES_ROUTE) { launchSingleTop = true }

fun NavController.navigateToPrivacy() = navigate(PRIVACY_ROUTE) { launchSingleTop = true }

fun NavController.navigateToIaAlgorithm() = navigate(IA_ROUTE) { launchSingleTop = true }
