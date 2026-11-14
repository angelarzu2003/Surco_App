package dev.angel.sonora.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.booleanResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.CircuitState
import dev.angel.sonora.core.domain.model.IntegrityReport
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.ProviderStatus
import dev.angel.sonora.core.domain.model.SignatureState
import dev.angel.sonora.core.domain.streaming.StartupEntry
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.SkeletonLines
import dev.angel.sonora.core.ui.format.joinSubtitle
import dev.angel.sonora.core.ui.format.providerLabel
import dev.angel.sonora.core.ui.glass.GlassCard
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.glass.TopBarTitle
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.settings.R as SettingsR
import java.util.Locale

/** Estado de cada plan de la cadena, para ver qué pasa sin conectar el teléfono a la computadora. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsRoute(onBack: () -> Unit, viewModel: DiagnosticsViewModel = hiltViewModel()) {
    val statuses by viewModel.statuses.collectAsStateWithLifecycle()
    val integrity by viewModel.integrity.collectAsStateWithLifecycle()
    val startups by viewModel.startups.collectAsStateWithLifecycle()
    // Herramienta de prueba: solo en la versión experimental.
    val showStartups = booleanResource(R.bool.show_test_tools)
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            SonoraTopBar(
                title = { TopBarTitle(stringResource(SettingsR.string.settings_diagnostics)) },
                navigationIcon = {
                    LiquidIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), onClick = onBack)
                },
            )
        },
    ) { padding ->
        val list = statuses
        if (list == null) {
            SkeletonLines(Modifier.padding(padding).padding(24.dp), lines = 6)
            return@Scaffold
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(top = 8.dp, bottom = LocalFloatingBarsPadding.current + 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            integrity?.let { report -> item(key = "security") { GlassCard { SecurityCard(report) } } }
            if (showStartups && startups.isNotEmpty()) item(key = "startups") { GlassCard { StartupCard(startups) } }
            if (list.all { it.successes24h + it.failures24h == 0 }) {
                item {
                    Text(
                        stringResource(SettingsR.string.diag_empty),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = Dimens.ScreenPadding),
                    )
                }
            }
            items(list, key = { it.provider.key }) { status -> GlassCard { ProviderCard(status) } }
        }
    }
}

@Composable
private fun ProviderCard(status: ProviderStatus) {
    val (stateLabel, stateColor) = when {
        !status.enabled -> stringResource(SettingsR.string.diag_off) to MaterialTheme.colorScheme.onSurfaceVariant
        status.circuit == CircuitState.OPEN -> stringResource(SettingsR.string.diag_open) to MaterialTheme.colorScheme.error
        status.circuit == CircuitState.HALF_OPEN -> stringResource(SettingsR.string.diag_half_open) to MaterialTheme.colorScheme.tertiary
        else -> stringResource(SettingsR.string.diag_closed) to HEALTHY
    }
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(stateColor, CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(providerLabel(status.provider), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(stateLabel, style = MaterialTheme.typography.labelMedium, color = stateColor)
        }
        Text(
            text = joinSubtitle(
                stringResource(SettingsR.string.diag_stats, status.successes24h, status.failures24h),
                status.latencyP95Ms?.let { stringResource(SettingsR.string.diag_latency, it) },
                stringResource(SettingsR.string.diag_score, String.format(Locale.ROOT, "%.2f", status.score)),
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        status.lastError?.let {
            Text(
                stringResource(SettingsR.string.diag_last_error, it),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Cuánto tardaron en sonar las últimas canciones en línea: el tiempo total y de qué dependió (si la dirección y el
 * comienzo del audio ya estaban listos). Sirve para ver en el propio teléfono si una lenta lo fue por YouTube o por la red.
 */
@Composable
private fun StartupCard(entries: List<StartupEntry>) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(SettingsR.string.diag_startups_title), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(SettingsR.string.diag_startups_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        entries.take(MAX_STARTUPS_SHOWN).forEach { entry ->
            val address = if (entry.fromCache) SettingsR.string.diag_startup_url_ready else SettingsR.string.diag_startup_url_asked
            val audio = if (entry.audioCached) SettingsR.string.diag_startup_audio_ready else SettingsR.string.diag_startup_audio_network
            Column {
                Text(stringResource(SettingsR.string.diag_startup_sound, entry.soundMs), style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = joinSubtitle(
                        ProviderId.entries.firstOrNull { it.key == entry.plan }?.let { providerLabel(it) } ?: entry.plan,
                        stringResource(address, entry.resolveMs),
                        stringResource(audio),
                        if (entry.cold) stringResource(SettingsR.string.diag_startup_cold) else null,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private const val MAX_STARTUPS_SHOWN = 10

/** Lo que la app sabe de su propia integridad y qué apaga por eso (plan, Fase 6). */
@Composable
private fun SecurityCard(report: IntegrityReport) {
    val ok = report.credentialsAllowed
    val color = if (ok) HEALTHY else MaterialTheme.colorScheme.error
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(color, CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(SettingsR.string.diag_security),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                stringResource(if (ok) SettingsR.string.diag_security_ok else SettingsR.string.diag_security_limited),
                style = MaterialTheme.typography.labelMedium,
                color = color,
            )
        }
        val signature = when (report.signature) {
            SignatureState.VERIFIED -> SettingsR.string.diag_signature_verified
            SignatureState.MISMATCH -> SettingsR.string.diag_signature_mismatch
            SignatureState.NOT_CONFIGURED -> SettingsR.string.diag_signature_dev
        }
        SecurityLine(stringResource(signature))
        SecurityLine(stringResource(if (report.rooted) SettingsR.string.diag_rooted else SettingsR.string.diag_not_rooted))
        SecurityLine(stringResource(if (report.hooked) SettingsR.string.diag_hooked else SettingsR.string.diag_not_hooked))
        if (!ok) SecurityLine(stringResource(SettingsR.string.diag_credentials_off))
        SecurityLine(stringResource(SettingsR.string.diag_cert, report.certSha256.take(CERT_PREFIX).ifBlank { "—" }))
    }
}

@Composable
private fun SecurityLine(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Lo justo de la huella para compararla a ojo con la de tu llave de firma. */
private const val CERT_PREFIX = 16

private val HEALTHY = Color(0xFF34C759)
