package dev.angel.sonora.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Feedback
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.nullOnFault
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalMessenger
import dev.angel.sonora.core.ui.actions.rememberSafeScope
import dev.angel.sonora.core.ui.component.SectionHeader
import dev.angel.sonora.core.ui.component.SkeletonLines
import dev.angel.sonora.core.ui.format.sourceLabel
import dev.angel.sonora.core.ui.glass.GlassCard
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.glass.TopBarTitle
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.settings.R as SettingsR
import kotlinx.coroutines.launch

/**
 * "Estado del servicio": si una canción en línea no carga, aquí se ve si es el servicio y se puede avisar. Reemplaza a
 * la pantalla Diagnóstico del modo técnico (que se quitó de la app).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServiceStatusRoute(onBack: () -> Unit, onReport: () -> Unit, viewModel: ServiceStatusViewModel = hiltViewModel()) {
    val services by viewModel.services.collectAsStateWithLifecycle()
    val logEnabled by viewModel.logEnabled.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberSafeScope()
    val messenger = LocalMessenger.current
    val emptyLog = stringResource(SettingsR.string.diagnostics_empty)
    val savedLog = stringResource(SettingsR.string.diagnostics_saved)
    val failedLog = stringResource(SettingsR.string.diagnostics_failed)

    // Lee el registro y hace algo con él; si está vacío, lo avisa.
    fun withLog(action: (String) -> Unit) = scope.launch {
        val text = viewModel.logText()
        if (text == null) messenger.show(emptyLog) else action(text)
    }
    val transparent = ListItemDefaults.colors(containerColor = Color.Transparent)
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            SonoraTopBar(
                title = { TopBarTitle(stringResource(SettingsR.string.service_status_title)) },
                navigationIcon = {
                    LiquidIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), onClick = onBack)
                },
            )
        },
    ) { padding ->
        val list = services
        if (list == null) {
            SkeletonLines(Modifier.padding(padding).padding(24.dp), lines = 3)
            return@Scaffold
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(top = 8.dp, bottom = LocalFloatingBarsPadding.current + 24.dp),
        ) {
            item {
                Text(
                    stringResource(SettingsR.string.service_status_intro),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp),
                )
            }
            item(key = "services") {
                GlassCard {
                    if (list.isEmpty()) {
                        ListItem(headlineContent = { Text(stringResource(SettingsR.string.service_status_none)) }, colors = transparent)
                    }
                    list.forEach { service ->
                        // Verde y rojo fijos: con el tema Rosa, el color principal se confundía con un aviso.
                        val color = if (service.ok) HEALTHY else MaterialTheme.colorScheme.error
                        ListItem(
                            headlineContent = { Text(sourceLabel(service.source)) },
                            supportingContent = {
                                val label = if (service.ok) SettingsR.string.service_status_ok else SettingsR.string.service_status_problem
                                Text(stringResource(label), color = color)
                            },
                            leadingContent = { Box(Modifier.size(10.dp).background(color, CircleShape)) },
                            colors = transparent,
                        )
                    }
                }
            }
            item { SectionHeader(stringResource(SettingsR.string.diagnostics_title)) }
            item(key = "diagnostics") {
                GlassCard {
                    ListItem(
                        headlineContent = { Text(stringResource(SettingsR.string.diagnostics_switch)) },
                        supportingContent = { Text(stringResource(SettingsR.string.diagnostics_desc)) },
                        leadingContent = { Icon(Icons.Rounded.BugReport, contentDescription = null) },
                        trailingContent = { Switch(checked = logEnabled, onCheckedChange = viewModel::setLogEnabled) },
                        colors = transparent,
                        modifier = Modifier.clickable { viewModel.setLogEnabled(!logEnabled) },
                    )
                    ListItem(
                        headlineContent = { Text(stringResource(SettingsR.string.diagnostics_share)) },
                        supportingContent = { Text(stringResource(SettingsR.string.diagnostics_share_desc)) },
                        leadingContent = { Icon(Icons.Rounded.Share, contentDescription = null) },
                        colors = transparent,
                        modifier = Modifier.clickable {
                            withLog { text ->
                                val send = nullOnFault(ErrorCode.PHONE_LOW_SPACE) { DiagnosticsLogActions.share(context, text) }
                                if (send == null) messenger.show(failedLog) else context.startActivity(send)
                            }
                        },
                    )
                    ListItem(
                        headlineContent = { Text(stringResource(SettingsR.string.diagnostics_save)) },
                        supportingContent = { Text(stringResource(SettingsR.string.diagnostics_save_desc)) },
                        leadingContent = { Icon(Icons.Rounded.Download, contentDescription = null) },
                        colors = transparent,
                        modifier = Modifier.clickable {
                            withLog { messenger.show(if (DiagnosticsLogActions.saveToDownloads(context, it)) savedLog else failedLog) }
                        },
                    )
                }
            }
            item { SectionHeader(stringResource(SettingsR.string.service_status_help)) }
            item(key = "report") {
                GlassCard {
                    ListItem(
                        headlineContent = { Text(stringResource(SettingsR.string.settings_report)) },
                        supportingContent = { Text(stringResource(SettingsR.string.service_status_report_desc)) },
                        leadingContent = { Icon(Icons.Rounded.Feedback, contentDescription = null) },
                        trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null) },
                        colors = transparent,
                        modifier = Modifier.clickable(onClick = onReport),
                    )
                }
            }
        }
    }
}

/** Verde que se lee bien en tema claro y oscuro. */
private val HEALTHY = Color(0xFF3FA66B)
