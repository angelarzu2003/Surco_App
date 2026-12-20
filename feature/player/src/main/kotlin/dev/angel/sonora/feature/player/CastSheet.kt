package dev.angel.sonora.feature.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.domain.playback.BROWSER_DEVICE
import dev.angel.sonora.core.domain.playback.CastDevice
import dev.angel.sonora.core.domain.playback.CastError
import dev.angel.sonora.core.domain.playback.CastStatus
import dev.angel.sonora.core.domain.playback.isXbox
import dev.angel.sonora.core.ui.component.SonoraSheet
import dev.angel.sonora.core.ui.component.rememberLocalNetworkAccess
import dev.angel.sonora.core.ui.theme.Dimens

/**
 * Elegir dónde se transmite: el navegador de la Xbox o la tele (la página de Surco, primero porque no depende de Play
 * To) o un aparato DLNA; al abrirse busca aparatos en la red.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CastSheet(
    status: CastStatus,
    onSearch: () -> Unit,
    onConnect: (CastDevice) -> Unit,
    onBrowser: () -> Unit,
    onStop: () -> Unit,
    onDismiss: () -> Unit,
) {
    // Android 17+ pide el permiso de red local antes de poder ver la Xbox (y para que el navegador llegue al teléfono).
    val search = rememberLocalNetworkAccess(onSearch)
    val browser = rememberLocalNetworkAccess(onBrowser)
    LaunchedEffect(Unit) { if (status.connected == null) search() }
    SonoraSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = Dimens.ScreenPadding).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.cast_title), style = MaterialTheme.typography.titleLarge)
            val connected = status.connected
            if (connected != null) {
                val name = if (connected.id == BROWSER_DEVICE.id) stringResource(R.string.cast_browser_name) else connected.name
                Text(
                    stringResource(R.string.cast_connected, name),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                status.browserAddress?.let {
                    Text(
                        stringResource(R.string.cast_browser_reopen, it),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onStop) { Text(stringResource(R.string.cast_stop)) }
                return@Column
            }
            if (status.connecting?.id == BROWSER_DEVICE.id) {
                BrowserWaiting(status, onCancel = onStop)
                return@Column
            }
            val idle = status.connecting == null
            val (xboxes, others) = status.devices.partition { it.isXbox }
            // Una Xbox de la lista se abre en su Edge (pedido del dueño: no al Reproductor multimedia).
            xboxes.forEach { xbox -> XboxRow(xbox, enabled = idle, onEdge = browser, onPlayTo = { onConnect(xbox) }) }
            BrowserRow(enabled = idle, onClick = browser)
            HorizontalDivider()
            Text(stringResource(R.string.cast_dlna_title), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(R.string.cast_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            status.connecting?.let { Text(stringResource(R.string.cast_connecting, it.name), style = MaterialTheme.typography.bodyMedium) }
            others.forEach { device -> DeviceRow(device, enabled = idle) { onConnect(device) } }
            if (status.searching) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.cast_searching), style = MaterialTheme.typography.bodyMedium)
                }
            }
            status.error?.let { error ->
                Text(errorText(error), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
            Text(
                stringResource(R.string.cast_xbox_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!status.searching) {
                val label = if (status.error == CastError.NO_PERMISSION) R.string.cast_allow else R.string.cast_search_again
                TextButton(onClick = search) { Text(stringResource(label)) }
            }
        }
    }
}

/** Una Xbox encontrada: tocarla abre Surco en su Edge. Play To (Reproductor multimedia) queda abajo, en chico. */
@Composable
private fun XboxRow(xbox: CastDevice, enabled: Boolean, onEdge: () -> Unit, onPlayTo: () -> Unit) {
    Column {
        Row(
            Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onEdge).padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(Icons.Rounded.Tv, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column {
                Text(xbox.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    stringResource(R.string.cast_xbox_edge),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        TextButton(onClick = onPlayTo, enabled = enabled) {
            Text(stringResource(R.string.cast_xbox_playto), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** El navegador primero: funciona aunque la Xbox no tenga Play To. */
@Composable
private fun BrowserRow(enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(Icons.Rounded.Tv, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column {
            Text(stringResource(R.string.cast_browser_title), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(
                stringResource(R.string.cast_browser_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Mientras se espera a la página. La primera vez (o si cambió la dirección): la dirección grande para escribirla en Edge
 * y cómo anclarla a Inicio. Después ya no se escribe nada: se abre el ancla en la Xbox y se conecta sola.
 */
@Composable
private fun BrowserWaiting(status: CastStatus, onCancel: () -> Unit) {
    val address = status.browserAddress
    val known = status.browserKnown && address != null
    if (known) {
        Text(stringResource(R.string.cast_browser_known_step), style = MaterialTheme.typography.bodyLarge)
    } else {
        Text(stringResource(R.string.cast_browser_step1), style = MaterialTheme.typography.bodyLarge)
    }
    when {
        address == null -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)

        known -> Text(address, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

        else -> Text(
            address,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
    }
    if (status.browserMoved && address != null) {
        val warning = MaterialTheme.colorScheme.error
        Text(stringResource(R.string.cast_browser_moved), style = MaterialTheme.typography.bodyMedium, color = warning)
    }
    if (!known) {
        Text(stringResource(R.string.cast_browser_step2), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.cast_browser_pin), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        Text(stringResource(R.string.cast_browser_waiting), style = MaterialTheme.typography.bodyMedium)
    }
    Text(
        stringResource(R.string.cast_browser_tip),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    TextButton(onClick = onCancel) { Text(stringResource(R.string.cast_browser_cancel)) }
}

@Composable
private fun DeviceRow(device: CastDevice, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(Icons.Rounded.Cast, contentDescription = null)
        Column {
            Text(device.name, style = MaterialTheme.typography.bodyLarge)
            device.model?.takeIf { it != device.name }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun errorText(error: CastError): String = stringResource(
    when (error) {
        CastError.NO_WIFI -> R.string.cast_error_wifi
        CastError.NOTHING_FOUND -> R.string.cast_error_none
        CastError.NOT_PLAYING -> R.string.cast_error_not_playing
        CastError.DEVICE_FAILED -> R.string.cast_error_device
        CastError.NO_PERMISSION -> R.string.cast_error_permission
    },
)

/** Ícono del botón: lleno mientras se transmite. */
internal fun castIcon(status: CastStatus) = if (status.connected != null) Icons.Rounded.CastConnected else Icons.Rounded.Cast
