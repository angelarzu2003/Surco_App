package dev.angel.sonora.feature.settings

import android.app.ActivityManager
import android.text.format.Formatter
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.recommendation.IaDownload
import dev.angel.sonora.core.domain.recommendation.IaInstalled
import dev.angel.sonora.core.domain.recommendation.IaKeyStatus
import dev.angel.sonora.core.domain.recommendation.IaModelsState
import dev.angel.sonora.core.domain.recommendation.IaRarity
import dev.angel.sonora.core.domain.recommendation.IaVariant
import dev.angel.sonora.core.domain.recommendation.RecommendationAlgorithm
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.SonoraDialog
import dev.angel.sonora.core.ui.glass.GlassCard
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.glass.TopBarTitle
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.settings.R as SettingsR

/** Cada opción: nombre, lo que pesa (aprox., antes de preguntar a GitHub), resumen y su "Más información". */
private class AlgorithmOption(
    val algorithm: RecommendationAlgorithm,
    @param:StringRes val name: Int,
    @param:StringRes val summary: Int,
    @param:StringRes val more: Int,
    val variant: IaVariant?,
)

private val OPTIONS = listOf(
    AlgorithmOption(
        RecommendationAlgorithm.CURRENT,
        SettingsR.string.ia_current,
        SettingsR.string.ia_current_summary,
        SettingsR.string.ia_more_current,
        null,
    ),
    AlgorithmOption(
        RecommendationAlgorithm.IA_LIGHT,
        SettingsR.string.ia_light,
        SettingsR.string.ia_light_summary,
        SettingsR.string.ia_more_light,
        IaVariant.LIGHT,
    ),
    AlgorithmOption(
        RecommendationAlgorithm.IA_FULL,
        SettingsR.string.ia_full,
        SettingsR.string.ia_full_summary,
        SettingsR.string.ia_more_full,
        IaVariant.FULL,
    ),
)

/**
 * Ajustes → Algoritmo de recomendación (ADR 0035). Bajar o actualizar un modelo lo decide el usuario; mientras no esté,
 * se sigue usando el algoritmo actual.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IaAlgorithmRoute(onBack: () -> Unit, viewModel: IaAlgorithmViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var info by rememberSaveable { mutableStateOf<RecommendationAlgorithm?>(null) }
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            SonoraTopBar(
                title = { TopBarTitle(stringResource(SettingsR.string.ia_title)) },
                navigationIcon = {
                    LiquidIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), onClick = onBack)
                },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = LocalFloatingBarsPadding.current + 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "intro") {
                Text(
                    stringResource(SettingsR.string.ia_intro),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = Dimens.ScreenPadding),
                )
            }
            OPTIONS.forEach { option ->
                item(key = option.algorithm.name) {
                    OptionCard(option, state, viewModel, onMore = { info = option.algorithm })
                }
            }
            // Solo con una IA elegida: es un ajuste del modelo (mejora A).
            if (state.algorithm != RecommendationAlgorithm.CURRENT) {
                item(key = "rarity") { RarityCard(state.rarity, viewModel::setRarity) }
            }
            item(key = "wifi") {
                GlassCard {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(SettingsR.string.ia_wifi_only))
                            Text(stringResource(SettingsR.string.ia_wifi_only_summary), style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = state.wifiOnly, onCheckedChange = viewModel::setWifiOnly)
                    }
                }
            }
        }
    }
    info?.let { algorithm ->
        OPTIONS.firstOrNull { it.algorithm == algorithm }?.let { option -> MoreInfoDialog(option, state, onDismiss = { info = null }) }
    }
}

@Composable
private fun OptionCard(option: AlgorithmOption, state: IaModelsState, viewModel: IaAlgorithmViewModel, onMore: () -> Unit) {
    val selected = state.algorithm == option.algorithm
    GlassCard {
        Row(
            Modifier
                .fillMaxWidth()
                .selectable(selected = selected, role = Role.RadioButton, onClick = { viewModel.choose(option.algorithm) })
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(8.dp))
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(stringResource(option.name), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                val summary = option.variant?.let { stringResource(option.summary, size(state, it)) } ?: stringResource(option.summary)
                Text(summary, style = MaterialTheme.typography.bodySmall)
                Text(
                    stringResource(SettingsR.string.ia_more),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 4.dp).clickable(onClick = onMore),
                )
            }
        }
        if (option.variant == IaVariant.FULL) LowMemoryNote()
        option.variant?.let { variant -> ModelStatus(variant, state, viewModel) }
    }
}

/** Instalado, bajando, esperando Wi-Fi, con versión nueva o sin bajar; y lo que se puede hacer en cada caso. */
@Composable
private fun ModelStatus(variant: IaVariant, state: IaModelsState, viewModel: IaAlgorithmViewModel) {
    val context = LocalContext.current
    val installed = state.installedInfo[variant]
    val update = state.updates.firstOrNull { it.variant == variant }
    Column(Modifier.fillMaxWidth().padding(start = 56.dp, end = 16.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        when (val download = state.download.takeIf { it.variantOrNull() == variant }) {
            is IaDownload.Running -> {
                val done = Formatter.formatShortFileSize(context, download.doneBytes)
                val total = Formatter.formatShortFileSize(context, download.totalBytes)
                Text(stringResource(SettingsR.string.ia_downloading, done, total), style = MaterialTheme.typography.labelMedium)
                LinearProgressIndicator(
                    progress = { if (download.totalBytes > 0) download.doneBytes.toFloat() / download.totalBytes else 0f },
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = viewModel::cancel) { Text(stringResource(SettingsR.string.ia_cancel)) }
            }

            is IaDownload.Waiting -> {
                Text(
                    stringResource(
                        when {
                            download.retrying -> SettingsR.string.ia_retrying
                            state.wifiOnly -> SettingsR.string.ia_waiting_wifi
                            else -> SettingsR.string.ia_waiting
                        },
                    ),
                    style = MaterialTheme.typography.labelMedium,
                )
                TextButton(onClick = viewModel::cancel) { Text(stringResource(SettingsR.string.ia_cancel)) }
            }

            is IaDownload.Failed -> TextButton(onClick = { viewModel.download(variant) }) {
                Text(stringResource(SettingsR.string.ia_failed), color = MaterialTheme.colorScheme.error)
            }

            else -> {
                InstalledActions(variant, installed, update?.version, size(state, variant), viewModel)
                // La llave del modelo elegido, si va cifrado (ADR 0039).
                if (installed != null && state.algorithm == variant.algorithm) KeyLine(state.key)
            }
        }
    }
}

/**
 * Cuánto se corrige la inclinación del modelo hacia lo popular: "Normal" (de fábrica), "Más desconocidas" o "Sin ajuste"
 * (para comparar). Opción de la experimental, sin pantalla nueva.
 */
@Composable
private fun RarityCard(selected: IaRarity, onSelect: (IaRarity) -> Unit) {
    GlassCard {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            Text(
                stringResource(SettingsR.string.ia_rarity),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            listOf(
                IaRarity.NORMAL to SettingsR.string.ia_rarity_normal,
                IaRarity.MORE_UNKNOWN to SettingsR.string.ia_rarity_more_unknown,
                IaRarity.OFF to SettingsR.string.ia_rarity_off,
            ).forEach { (rarity, label) ->
                Row(
                    Modifier.fillMaxWidth().selectable(selected = rarity == selected, role = Role.RadioButton) { onSelect(rarity) }
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = rarity == selected, onClick = null)
                    Text(stringResource(label), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 12.dp))
                }
            }
        }
    }
}

/** "Llave del modelo: lista", "pendiente (sin red)" o "rechazada: <motivo>"; nada si el modelo no va cifrado. */
@Composable
private fun KeyLine(key: IaKeyStatus) {
    val text = when (key) {
        IaKeyStatus.NotNeeded -> return
        IaKeyStatus.Ready -> stringResource(SettingsR.string.ia_key_ready)
        IaKeyStatus.Pending -> stringResource(SettingsR.string.ia_key_pending)
        is IaKeyStatus.Rejected -> stringResource(SettingsR.string.ia_key_rejected, key.reason)
    }
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = if (key is IaKeyStatus.Rejected) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun InstalledActions(variant: IaVariant, installed: IaInstalled?, newer: Int?, size: String, viewModel: IaAlgorithmViewModel) {
    var confirming by rememberSaveable { mutableStateOf(false) }
    if (installed == null) {
        Text(stringResource(SettingsR.string.ia_not_installed), style = MaterialTheme.typography.labelMedium)
        TextButton(onClick = { viewModel.download(variant) }) { Text(stringResource(SettingsR.string.ia_download)) }
        return
    }
    // Dónde está y cuánto ocupa: en la carpeta Surco no se suma al peso de la app (sí al almacenamiento del teléfono).
    val onDisk = Formatter.formatShortFileSize(LocalContext.current, installed.bytes)
    val where = installed.folder ?: stringResource(SettingsR.string.ia_app_folder)
    Text(
        stringResource(SettingsR.string.ia_installed_detail, installed.version, onDisk, where),
        style = MaterialTheme.typography.labelMedium,
    )
    if (newer != null) {
        Text(
            stringResource(SettingsR.string.ia_update_available, newer),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (newer != null) TextButton(onClick = { viewModel.download(variant) }) { Text(stringResource(SettingsR.string.ia_update)) }
        TextButton(onClick = { confirming = true }) {
            Text(stringResource(SettingsR.string.ia_remove_size, size), color = MaterialTheme.colorScheme.error)
        }
    }
    if (confirming) {
        val name = stringResource(if (variant == IaVariant.LIGHT) SettingsR.string.ia_light else SettingsR.string.ia_full)
        SonoraDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(SettingsR.string.ia_remove_title, name)) },
            text = { Text(stringResource(SettingsR.string.ia_remove_message, size)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirming = false
                        viewModel.remove(variant)
                    },
                ) { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

/**
 * En un teléfono con poca memoria (menos de 4 GB, o que Android marca de pocos recursos) se recomienda la ligera: la
 * completa funciona, pero ocupa más memoria y Android podría cerrar la app más seguido en segundo plano.
 */
@Composable
private fun LowMemoryNote() {
    val context = LocalContext.current
    val memory = remember {
        val manager = context.getSystemService(ActivityManager::class.java)
        val info = ActivityManager.MemoryInfo().also { manager?.getMemoryInfo(it) }
        info.totalMem.takeIf { manager?.isLowRamDevice == true || it in 1 until LOW_MEMORY_BYTES }
    } ?: return
    Text(
        stringResource(SettingsR.string.ia_low_memory, Formatter.formatShortFileSize(context, memory)),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.padding(start = 56.dp, end = 16.dp, bottom = 8.dp),
    )
}

/** Un teléfono de 4 GB reporta un poco menos (lo que usa el sistema): por debajo de esto se recomienda la ligera. */
private const val LOW_MEMORY_BYTES = 3_500_000_000L

/** Cómo funciona cada opción, en palabras simples, y qué mejora la última versión publicada (sus notas). */
@Composable
private fun MoreInfoDialog(option: AlgorithmOption, state: IaModelsState, onDismiss: () -> Unit) {
    val notes = option.variant?.let { state.available[it]?.notes }?.takeIf { it.isNotBlank() }
    SonoraDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(option.name)) },
        text = {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(option.more))
                IaRequirements(option.variant)
                if (notes != null) {
                    Text(stringResource(SettingsR.string.ia_whats_new), style = MaterialTheme.typography.titleSmall)
                    Text(notes, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(SettingsR.string.ia_close)) } },
    )
}

/** Lo que pesa: lo publicado si ya se sabe; si no, lo aproximado. */
@Composable
private fun size(state: IaModelsState, variant: IaVariant): String {
    val bytes = state.available[variant]?.bytes ?: if (variant == IaVariant.LIGHT) LIGHT_BYTES else FULL_BYTES
    return Formatter.formatShortFileSize(LocalContext.current, bytes)
}

/** Lo que pesan los primeros modelos publicados (2026-11), mientras no se sabe lo de ahora. */
private const val LIGHT_BYTES = 645_000_000L
private const val FULL_BYTES = 1_294_000_000L

private fun IaDownload.variantOrNull(): IaVariant? = when (this) {
    is IaDownload.Running -> variant
    is IaDownload.Waiting -> variant
    is IaDownload.Failed -> variant
    IaDownload.Idle -> null
}
