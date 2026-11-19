package dev.angel.sonora.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import dev.angel.sonora.core.domain.model.DownloadStorage
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.ui.format.formatStorage
import dev.angel.sonora.feature.settings.R as SettingsR

/**
 * Ajustes → Descargas: solo descargadas, con Wi-Fi, cifrado y límite. Los catálogos, la cadena de YouTube, sus
 * servidores y claves ya no se muestran en ningún lado (se quitó el modo técnico): todo viene encendido como debe y el
 * estado de cada servicio está en "Estado del servicio".
 */
@Composable
internal fun DownloadSettings(settings: StreamingSettings, onUpdate: ((StreamingSettings) -> StreamingSettings) -> Unit) {
    SwitchRow(
        stringResource(SettingsR.string.settings_offline_mode),
        stringResource(SettingsR.string.settings_offline_mode_desc),
        settings.offlineMode,
    ) {
        onUpdate { s -> s.copy(offlineMode = it) }
    }
    SwitchRow(stringResource(SettingsR.string.settings_wifi_only), null, settings.downloadOnWifiOnly) {
        onUpdate { s -> s.copy(downloadOnWifiOnly = it) }
    }
    SwitchRow(
        stringResource(SettingsR.string.settings_encrypt_downloads),
        stringResource(SettingsR.string.settings_encrypt_downloads_desc),
        settings.encryptDownloads,
    ) {
        onUpdate { s -> s.copy(encryptDownloads = it) }
    }
    val limit = settings.downloadLimitMb
    ListItem(
        headlineContent = { Text(stringResource(SettingsR.string.settings_download_limit)) },
        supportingContent = {
            Text(
                if (limit == 0) {
                    stringResource(SettingsR.string.settings_download_limit_none)
                } else {
                    formatStorage(limit * DownloadStorage.BYTES_PER_MB)
                },
            )
        },
        colors = Transparent,
        modifier = Modifier.clickable {
            val limits = StreamingSettings.DOWNLOAD_LIMITS_MB
            onUpdate { s -> s.copy(downloadLimitMb = limits[(limits.indexOf(limit) + 1) % limits.size]) }
        },
    )
}

@Composable
private fun SwitchRow(title: String, description: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = description?.let { { Text(it) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        colors = Transparent,
        modifier = Modifier.clickable(role = Role.Switch) { onChange(!checked) },
    )
}

private val Transparent: ListItemColors
    @Composable get() = ListItemDefaults.colors(containerColor = Color.Transparent)
