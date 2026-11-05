package dev.angel.sonora.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import dev.angel.sonora.core.domain.model.DownloadStorage
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.SonoraDialog
import dev.angel.sonora.core.ui.component.SonoraTextField
import dev.angel.sonora.core.ui.format.formatStorage
import dev.angel.sonora.feature.settings.R as SettingsR

/** Qué texto se está editando en el diálogo. */
private enum class EditField { JAMENDO_ID, YTDLP_URL, YTDLP_TOKEN, LASTFM_KEY, ACOUSTID_KEY }

/**
 * Descargas y, en el modo técnico, las fuentes en línea: interruptores por catálogo, la cadena de YouTube A–D y sus
 * direcciones, claves, cifrado, caché y diagnóstico. Claves y direcciones se guardan cifradas; nunca van en el APK.
 * Sin [technical] solo se ve "Solo descargadas", "Descargar solo con Wi-Fi" y "Límite de descargas".
 */
@Composable
internal fun OnlineSourcesSettings(
    settings: StreamingSettings,
    onUpdate: ((StreamingSettings) -> StreamingSettings) -> Unit,
    onOpenDiagnostics: () -> Unit,
    included: IncludedKeys = IncludedKeys(),
    technical: Boolean = true,
) {
    var editing by rememberSaveable { mutableStateOf<EditField?>(null) }

    // Catálogos, cadena de YouTube y claves: solo en el modo técnico. En el uso normal no aportan nada (todo viene
    // encendido como debe) y la sección se queda con lo de descargar.
    if (technical) {
        CatalogRows(settings, onUpdate, included) { editing = it }
        HorizontalDivider()
    }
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
    if (technical) {
        SwitchRow(
            stringResource(SettingsR.string.settings_encrypt_downloads),
            stringResource(SettingsR.string.settings_encrypt_downloads_desc),
            settings.encryptDownloads,
        ) {
            onUpdate { s -> s.copy(encryptDownloads = it) }
        }
    }
    val limit = settings.downloadLimitMb
    ValueRow(
        stringResource(SettingsR.string.settings_download_limit),
        if (limit ==
            0
        ) {
            stringResource(SettingsR.string.settings_download_limit_none)
        } else {
            formatStorage(limit * DownloadStorage.BYTES_PER_MB)
        },
    ) {
        val limits = StreamingSettings.DOWNLOAD_LIMITS_MB
        onUpdate { s -> s.copy(downloadLimitMb = limits[(limits.indexOf(limit) + 1) % limits.size]) }
    }
    if (technical) {
        ValueRow(
            stringResource(SettingsR.string.settings_cache),
            stringResource(SettingsR.string.settings_cache_value, settings.cacheSizeMb),
        ) {
            val sizes = StreamingSettings.CACHE_SIZES_MB
            val next = sizes[(sizes.indexOf(settings.cacheSizeMb) + 1) % sizes.size]
            onUpdate { s -> s.copy(cacheSizeMb = next) }
        }
        ListItem(
            headlineContent = { Text(stringResource(SettingsR.string.settings_diagnostics)) },
            supportingContent = { Text(stringResource(SettingsR.string.settings_diagnostics_desc)) },
            trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null) },
            colors = Transparent,
            modifier = Modifier.clickable(onClick = onOpenDiagnostics),
        )
    }

    editing?.let { field ->
        val (title, current) = when (field) {
            EditField.JAMENDO_ID -> stringResource(SettingsR.string.settings_jamendo_client_id) to settings.jamendoClientId
            EditField.YTDLP_URL -> stringResource(SettingsR.string.settings_ytdlp_url) to settings.ytDlpUrl
            EditField.YTDLP_TOKEN -> stringResource(SettingsR.string.settings_ytdlp_token) to settings.ytDlpToken
            EditField.LASTFM_KEY -> stringResource(SettingsR.string.settings_lastfm) to settings.lastFmApiKey
            EditField.ACOUSTID_KEY -> stringResource(SettingsR.string.settings_acoustid) to settings.acoustIdKey
        }
        TextFieldDialog(
            title = title,
            initial = current,
            isUrl = field == EditField.YTDLP_URL,
            isSecret =
                field == EditField.JAMENDO_ID || field == EditField.YTDLP_TOKEN || field == EditField.LASTFM_KEY ||
                    field == EditField.ACOUSTID_KEY,
            onDismiss = { editing = null },
            onSave = { value ->
                editing = null
                onUpdate { s ->
                    when (field) {
                        EditField.JAMENDO_ID -> s.copy(jamendoClientId = value)
                        EditField.YTDLP_URL -> s.copy(ytDlpUrl = value)
                        EditField.YTDLP_TOKEN -> s.copy(ytDlpToken = value)
                        EditField.LASTFM_KEY -> s.copy(lastFmApiKey = value)
                        EditField.ACOUSTID_KEY -> s.copy(acoustIdKey = value)
                    }
                }
            },
        )
    }
}

/** Catálogos (Audius, Archive, Jamendo, YouTube) y la cadena de YouTube con sus claves: lo del modo técnico. */
@Composable
private fun CatalogRows(
    settings: StreamingSettings,
    onUpdate: ((StreamingSettings) -> StreamingSettings) -> Unit,
    included: IncludedKeys,
    onEdit: (EditField) -> Unit,
) {
    SwitchRow(stringResource(R.string.source_audius), stringResource(SettingsR.string.settings_audius_desc), settings.audiusEnabled) {
        onUpdate { s -> s.copy(audiusEnabled = it) }
    }
    SwitchRow(stringResource(R.string.source_archive), stringResource(SettingsR.string.settings_archive_desc), settings.archiveEnabled) {
        onUpdate { s -> s.copy(archiveEnabled = it) }
    }
    SwitchRow(stringResource(R.string.source_jamendo), stringResource(SettingsR.string.settings_jamendo_desc), settings.jamendoEnabled) {
        onUpdate { s -> s.copy(jamendoEnabled = it) }
    }
    if (settings.jamendoEnabled) {
        ValueRow(stringResource(SettingsR.string.settings_jamendo_client_id), masked(settings.jamendoClientId)) {
            onEdit(EditField.JAMENDO_ID)
        }
    }
    HorizontalDivider()
    SwitchRow(stringResource(R.string.source_youtube), stringResource(SettingsR.string.settings_youtube_desc), settings.youtubeEnabled) {
        onUpdate { s -> s.copy(youtubeEnabled = it) }
    }
    if (settings.youtubeEnabled) {
        SwitchRow(stringResource(SettingsR.string.settings_newpipe), null, settings.newPipeEnabled) {
            onUpdate { s -> s.copy(newPipeEnabled = it) }
        }
        // Sin dirección propia, los planes B y C usan servidores públicos que se eligen solos.
        ValueRow(
            stringResource(SettingsR.string.settings_ytdlp),
            settings.ytDlpUrl.ifBlank {
                stringResource(SettingsR.string.settings_ytdlp_auto)
            },
        ) {
            onEdit(EditField.YTDLP_URL)
        }
        if (settings.ytDlpUrl.isNotBlank()) {
            ValueRow(stringResource(SettingsR.string.settings_ytdlp_token), masked(settings.ytDlpToken)) { onEdit(EditField.YTDLP_TOKEN) }
            // Huellas fijadas en la primera conexión: olvidarlas solo si renovaste el certificado del servicio.
            if (settings.ytDlpPins.isNotEmpty()) {
                ValueRow(
                    stringResource(SettingsR.string.settings_ytdlp_pinned),
                    stringResource(SettingsR.string.settings_ytdlp_forget_pin),
                ) {
                    onUpdate { it.copy(ytDlpPins = emptySet()) }
                }
            }
        }
        SwitchRow(
            stringResource(SettingsR.string.settings_innertube),
            stringResource(SettingsR.string.settings_innertube_desc),
            settings.innerTubeEnabled,
        ) {
            onUpdate { s -> s.copy(innerTubeEnabled = it) }
        }
        if (settings.ytDlpUrl.isBlank()) {
            SwitchRow(
                stringResource(SettingsR.string.settings_public_servers),
                stringResource(SettingsR.string.settings_public_servers_desc),
                settings.publicServersAllowed,
            ) {
                onUpdate { s -> s.copy(publicServersAllowed = it) }
            }
        }
    }
    run {
        ValueRow(
            stringResource(SettingsR.string.settings_lastfm),
            keySummary(settings.lastFmApiKey, included.lastFm, SettingsR.string.settings_lastfm_desc),
        ) { onEdit(EditField.LASTFM_KEY) }
        ValueRow(
            stringResource(SettingsR.string.settings_acoustid),
            keySummary(settings.acoustIdKey, included.acoustId, SettingsR.string.settings_acoustid_desc),
        ) { onEdit(EditField.ACOUSTID_KEY) }
    }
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

@Composable
private fun ValueRow(title: String, value: String?, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = {
            Text(
                text = value ?: stringResource(SettingsR.string.settings_not_set),
                color = if (value == null) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = NOT_SET_ALPHA) else Color.Unspecified,
            )
        },
        colors = Transparent,
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** La clave propia (oculta) si hay una; si no, si Sonora ya trae la suya. */
@Composable
private fun keySummary(key: String, included: Boolean, description: Int): String = masked(key) ?: stringResource(
    if (included) SettingsR.string.settings_key_included else description,
)

/** Los secretos se muestran a medias: "abcd••••". */
private fun masked(secret: String): String? = secret.takeIf { it.isNotBlank() }?.let { it.take(VISIBLE_SECRET_CHARS) + "••••" }

@Composable
private fun TextFieldDialog(
    title: String,
    initial: String,
    isUrl: Boolean,
    isSecret: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    // Solo HTTPS: el tráfico sin cifrar está bloqueado en toda la app.
    val invalid = isUrl && value.isNotBlank() && !value.trim().startsWith("https://")
    SonoraDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            SonoraTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                isError = invalid,
                supportingText = if (invalid) {
                    { Text(stringResource(SettingsR.string.settings_must_be_https)) }
                } else {
                    null
                },
                visualTransformation = if (isSecret) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(keyboardType = if (isUrl) KeyboardType.Uri else KeyboardType.Password),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(value.trim()) }, enabled = !invalid) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

private val Transparent: ListItemColors
    @Composable get() = ListItemDefaults.colors(containerColor = Color.Transparent)

private const val VISIBLE_SECRET_CHARS = 4
private const val NOT_SET_ALPHA = 0.7f
