package dev.angel.sonora.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.EqBands
import dev.angel.sonora.core.domain.model.EqPreset
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.glass.GlassCard
import dev.angel.sonora.core.ui.glass.GlassChipGroup
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.glass.MinimalSlider
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.glass.TopBarTitle
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.settings.R as SettingsR
import java.text.DecimalFormat

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqualizerRoute(onBack: () -> Unit, viewModel: EqualizerViewModel = hiltViewModel()) {
    val audio by viewModel.audio.collectAsStateWithLifecycle()
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            SonoraTopBar(
                title = { TopBarTitle(stringResource(SettingsR.string.settings_equalizer)) },
                navigationIcon = {
                    LiquidIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), onClick = onBack)
                },
                actions = { TextButton(onClick = viewModel::reset) { Text(stringResource(SettingsR.string.eq_reset)) } },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = LocalFloatingBarsPadding.current + 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                GlassCard {
                    ListItem(
                        headlineContent = { Text(stringResource(SettingsR.string.eq_enabled)) },
                        trailingContent = { Switch(checked = audio.equalizerEnabled, onCheckedChange = null) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable(role = Role.Switch) { viewModel.setEnabled(!audio.equalizerEnabled) },
                    )
                }
            }
            item {
                GlassChipGroup(
                    options = EqPreset.entries,
                    selected = audio.preset,
                    onSelect = viewModel::choosePreset,
                    label = { stringResource(it.label) },
                )
            }
            item {
                GlassCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        // La preamplificación tiene un nombre largo: va como título sobre su barra.
                        Text(stringResource(SettingsR.string.eq_preamp), style = MaterialTheme.typography.labelLarge)
                        GainRow(
                            "",
                            audio.preampDb,
                            EqBands.MIN_DB..0f,
                            audio.equalizerEnabled,
                            viewModel::setPreamp,
                        )
                        EqBands.CENTERS_HZ.forEachIndexed { band, hz ->
                            GainRow(
                                bandLabel(hz),
                                audio.gainsDb.getOrElse(band) {
                                    0f
                                },
                                EqBands.MIN_DB..EqBands.MAX_DB,
                                audio.equalizerEnabled,
                            ) {
                                viewModel.setBand(band, it)
                            }
                        }
                    }
                }
            }
            item {
                Text(
                    stringResource(SettingsR.string.eq_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Dimens.ScreenPadding),
                )
            }
        }
    }
}

@Composable
private fun GainRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, enabled: Boolean, onChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(LABEL_WIDTH))
        MinimalSlider(value = value, onValueChange = onChange, valueRange = range, enabled = enabled, modifier = Modifier.weight(1f))
        Text(
            stringResource(SettingsR.string.eq_db, DB_FORMAT.format(value)),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(VALUE_WIDTH).padding(start = 8.dp),
        )
    }
}

@Composable
private fun bandLabel(hz: Int): String = if (hz >= HZ_PER_KHZ) {
    stringResource(SettingsR.string.eq_band_khz, DecimalFormat("0.#").format(hz / HZ_PER_KHZ.toDouble()))
} else {
    stringResource(SettingsR.string.eq_band_hz, hz.toString())
}

private val EqPreset.label: Int
    get() = when (this) {
        EqPreset.FLAT -> SettingsR.string.eq_flat
        EqPreset.BASS -> SettingsR.string.eq_bass
        EqPreset.TREBLE -> SettingsR.string.eq_treble
        EqPreset.VOCAL -> SettingsR.string.eq_vocal
        EqPreset.ROCK -> SettingsR.string.eq_rock
        EqPreset.ELECTRONIC -> SettingsR.string.eq_electronic
        EqPreset.ACOUSTIC -> SettingsR.string.eq_acoustic
        EqPreset.CLASSICAL -> SettingsR.string.eq_classical
        EqPreset.CUSTOM -> SettingsR.string.eq_custom
    }

private val DB_FORMAT = DecimalFormat("+0.#;-0.#")
private const val HZ_PER_KHZ = 1000
private val LABEL_WIDTH = 64.dp
private val VALUE_WIDTH = 72.dp
