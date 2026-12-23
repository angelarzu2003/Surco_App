package dev.angel.sonora.feature.report

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import dev.angel.sonora.core.ui.navigation.openScreen
import dev.angel.sonora.core.ui.navigation.screen

const val REPORT_ROUTE = "report"

fun NavController.navigateToReport() = openScreen(REPORT_ROUTE)

fun NavGraphBuilder.reportScreen(onBack: () -> Unit) {
    screen(REPORT_ROUTE) { ReportRoute(onBack) }
}
