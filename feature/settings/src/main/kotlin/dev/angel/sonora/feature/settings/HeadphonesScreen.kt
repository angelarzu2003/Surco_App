package dev.angel.sonora.feature.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.HeadsetOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.AudioOutput
import dev.angel.sonora.core.domain.model.AudioRoute
import dev.angel.sonora.core.domain.model.BluetoothCodec
import dev.angel.sonora.core.domain.model.Headphones
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.SectionHeader
import dev.angel.sonora.core.ui.glass.GlassCard
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.glass.TopBarTitle
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.settings.R as SettingsR

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HeadphonesRoute(onBack: () -> Unit, viewModel: HeadphonesViewModel = hiltViewModel()) {
    val route by viewModel.route.collectAsStateWithLifecycle()
    val known by viewModel.known.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose {}
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { viewModel.refresh() }
    val transparent = ListItemDefaults.colors(containerColor = Color.Transparent)
    val connected = known.firstOrNull { it.connected }
    val others = known.filterNot { it.connected }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            SonoraTopBar(
                title = { TopBarTitle(stringResource(SettingsR.string.headphones_title)) },
                navigationIcon = {
                    LiquidIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), onClick = onBack)
                },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(top = 8.dp, bottom = LocalFloatingBarsPadding.current + 24.dp),
        ) {
            item { SectionHeader(stringResource(SettingsR.string.headphones_connected)) }
            item(key = "connected") {
                GlassCard {
                    when {
                        connected != null -> HeadphonesDetails(connected, route)

                        route.output == AudioOutput.BLUETOOTH -> ListItem(
                            headlineContent = { Text(route.deviceName ?: stringResource(SettingsR.string.headphones_bluetooth)) },
                            leadingContent = { Icon(Icons.Rounded.Headphones, contentDescription = null) },
                            colors = transparent,
                        )

                        else -> ListItem(
                            headlineContent = { Text(stringResource(SettingsR.string.headphones_none)) },
                            supportingContent = { Text(stringResource(SettingsR.string.headphones_none_desc)) },
                            leadingContent = { Icon(Icons.Rounded.HeadsetOff, contentDescription = null) },
                            colors = transparent,
                        )
                    }
                    if (route.codecsNeedPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        Hint(stringResource(SettingsR.string.headphones_permission_desc))
                        TextButton(
                            onClick = { permission.launch(Manifest.permission.BLUETOOTH_CONNECT) },
                            modifier = Modifier.padding(horizontal = 8.dp),
                        ) { Text(stringResource(SettingsR.string.headphones_permission)) }
                    }
                }
            }
            item(key = "explain") { Hint(stringResource(SettingsR.string.headphones_explain)) }
            if (route.supportedCodecs.isNotEmpty()) {
                item(key = "phone") {
                    Hint(stringResource(SettingsR.string.headphones_phone_codecs, route.supportedCodecs.joinToString()))
                }
            }
            if (others.isNotEmpty()) {
                item { SectionHeader(stringResource(SettingsR.string.headphones_seen)) }
                item(key = "seen") {
                    GlassCard {
                        others.forEach { headphones ->
                            ListItem(
                                headlineContent = { Text(headphones.name ?: stringResource(SettingsR.string.headphones_bluetooth)) },
                                supportingContent = {
                                    Text(
                                        headphones.best?.let { stringResource(SettingsR.string.headphones_max, codecText(it)) }
                                            ?: stringResource(SettingsR.string.headphones_unknown_short),
                                    )
                                },
                                leadingContent = { Icon(Icons.Rounded.Headphones, contentDescription = null) },
                                colors = transparent,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Nombre, códec en uso y lo máximo que pueden; si algo no se sabe todavía, cómo hacer que Android lo diga. */
@Composable
private fun HeadphonesDetails(headphones: Headphones, route: AudioRoute) {
    val transparent = ListItemDefaults.colors(containerColor = Color.Transparent)
    ListItem(
        headlineContent = { Text(headphones.name ?: route.deviceName ?: stringResource(SettingsR.string.headphones_bluetooth)) },
        supportingContent = { Text(stringResource(SettingsR.string.headphones_bluetooth)) },
        leadingContent = { Icon(Icons.Rounded.Headphones, contentDescription = null) },
        colors = transparent,
    )
    val inUse = headphones.inUse
    val best = headphones.best
    if (inUse == null && best == null) {
        Hint(stringResource(SettingsR.string.headphones_unknown))
        return
    }
    inUse?.let { InfoRow(stringResource(SettingsR.string.headphones_in_use), codecText(it)) }
    best?.let { InfoRow(stringResource(SettingsR.string.headphones_best), codecText(it)) }
    val also = headphones.capabilities.filterNot { it.kind == best?.kind }
    if (also.isNotEmpty()) InfoRow(stringResource(SettingsR.string.headphones_also), also.joinToString { it.kind.displayName })
    if (headphones.belowBest && best != null) {
        Hint(stringResource(SettingsR.string.headphones_below_best, best.kind.displayName))
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    ListItem(
        overlineContent = { Text(label) },
        headlineContent = { Text(value) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp),
    )
}

/** "LDAC · 24 bits / 96 kHz · hasta 990 kbps" (lo que se sepa). */
@Composable
internal fun codecText(codec: BluetoothCodec): String {
    val parts = buildList {
        add(codec.kind.displayName)
        val bits = codec.bitsPerSample
        val rate = codec.sampleRateHz
        if (bits != null && rate != null) {
            add(stringResource(SettingsR.string.headphones_resolution, bits, formatKhz(rate)))
        } else if (rate != null) {
            add(stringResource(SettingsR.string.headphones_khz, formatKhz(rate)))
        }
        codec.kind.maxKbps?.let { add(stringResource(SettingsR.string.headphones_up_to_kbps, it)) }
    }
    return parts.joinToString(" · ")
}

private const val HZ_PER_KHZ = 1000.0

/** 44100 → "44.1"; 96000 → "96". */
internal fun formatKhz(hz: Int): String {
    val khz = hz / HZ_PER_KHZ
    return if (khz % 1.0 == 0.0) khz.toInt().toString() else "%.1f".format(java.util.Locale.ROOT, khz)
}
