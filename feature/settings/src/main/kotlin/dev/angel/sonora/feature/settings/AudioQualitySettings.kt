package dev.angel.sonora.feature.settings

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import dev.angel.sonora.core.domain.model.AudioEffectsSettings
import dev.angel.sonora.core.domain.model.EqPreset
import dev.angel.sonora.core.domain.model.QualityProfile
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.SonoraDialog

/**
 * Ajustes → Calidad de audio: un perfil para escuchar en línea y otro para descargar. La descarga del audio al chip
 * (offload) y el USB bit-perfect son del modo técnico.
 */
@Composable
internal fun AudioQualitySettings(
    settings: StreamingSettings,
    onUpdate: ((StreamingSettings) -> StreamingSettings) -> Unit,
    audio: AudioEffectsSettings,
    onUpdateAudio: ((AudioEffectsSettings) -> AudioEffectsSettings) -> Unit,
    onOpenEqualizer: () -> Unit,
    technical: Boolean = true,
) {
    var choosing by rememberSaveable { mutableStateOf<Boolean?>(null) } // true = streaming, false = descargas

    ProfileRow(stringResource(R.string.settings_stream_quality), settings.streamQuality) { choosing = true }
    ProfileRow(stringResource(R.string.settings_download_quality), settings.downloadQuality) { choosing = false }
    ListItem(
        headlineContent = { Text(stringResource(R.string.settings_equalizer)) },
        supportingContent = {
            Text(if (audio.equalizerEnabled) stringResource(audio.preset.labelRes) else stringResource(R.string.settings_equalizer_off))
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onOpenEqualizer),
    )
    SwitchItem(stringResource(R.string.settings_normalize), stringResource(R.string.settings_normalize_desc), audio.normalizeVolume) {
        onUpdateAudio { a -> a.copy(normalizeVolume = it) }
    }
    if (technical) {
        SwitchItem(
            stringResource(R.string.settings_offload),
            stringResource(
                if (audio.batteryOffload &&
                    !audio.offloadActive
                ) {
                    R.string.settings_offload_blocked
                } else {
                    R.string.settings_offload_desc
                },
            ),
            audio.batteryOffload,
        ) {
            onUpdateAudio { a -> a.copy(batteryOffload = it) }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            SwitchItem(
                stringResource(R.string.settings_bit_perfect),
                stringResource(R.string.settings_bit_perfect_desc),
                audio.bitPerfectUsb,
            ) {
                onUpdateAudio { a -> a.copy(bitPerfectUsb = it) }
            }
        }
    }

    choosing?.let { streaming ->
        val current = if (streaming) settings.streamQuality else settings.downloadQuality
        ProfileDialog(
            title = stringResource(if (streaming) R.string.settings_stream_quality else R.string.settings_download_quality),
            selected = current,
            onDismiss = { choosing = null },
            onSelect = { profile ->
                choosing = null
                onUpdate { if (streaming) it.copy(streamQuality = profile) else it.copy(downloadQuality = profile) }
            },
        )
    }
}

@Composable
private fun SwitchItem(title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(description) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(role = Role.Switch) { onChange(!checked) },
    )
}

private val EqPreset.labelRes: Int
    get() = when (this) {
        EqPreset.FLAT -> R.string.eq_flat
        EqPreset.BASS -> R.string.eq_bass
        EqPreset.TREBLE -> R.string.eq_treble
        EqPreset.VOCAL -> R.string.eq_vocal
        EqPreset.ROCK -> R.string.eq_rock
        EqPreset.ELECTRONIC -> R.string.eq_electronic
        EqPreset.ACOUSTIC -> R.string.eq_acoustic
        EqPreset.CLASSICAL -> R.string.eq_classical
        EqPreset.CUSTOM -> R.string.eq_custom
    }

@Composable
private fun ProfileRow(title: String, profile: QualityProfile, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(stringResource(profile.label)) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun ProfileDialog(title: String, selected: QualityProfile, onDismiss: () -> Unit, onSelect: (QualityProfile) -> Unit) {
    SonoraDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                QualityProfile.entries.forEach { profile ->
                    ListItem(
                        headlineContent = { Text(stringResource(profile.label)) },
                        supportingContent = { Text(stringResource(profile.description)) },
                        leadingContent = { RadioButton(selected = profile == selected, onClick = null) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.selectable(selected = profile == selected, role = Role.RadioButton) { onSelect(profile) },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
    )
}

private val QualityProfile.label: Int
    get() = when (this) {
        QualityProfile.MAX -> R.string.quality_profile_max
        QualityProfile.HIGH -> R.string.quality_profile_high
        QualityProfile.BALANCED -> R.string.quality_profile_balanced
        QualityProfile.SAVER -> R.string.quality_profile_saver
        QualityProfile.AUTO -> R.string.quality_profile_auto
    }

private val QualityProfile.description: Int
    get() = when (this) {
        QualityProfile.MAX -> R.string.quality_profile_max_desc
        QualityProfile.HIGH -> R.string.quality_profile_high_desc
        QualityProfile.BALANCED -> R.string.quality_profile_balanced_desc
        QualityProfile.SAVER -> R.string.quality_profile_saver_desc
        QualityProfile.AUTO -> R.string.quality_profile_auto_desc
    }
