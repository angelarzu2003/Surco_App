package dev.angel.sonora.feature.settings

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.HeadsetOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.AudioOutput
import dev.angel.sonora.core.domain.model.AudioRoute
import dev.angel.sonora.core.domain.model.BluetoothQuality
import dev.angel.sonora.core.domain.model.Headphones
import dev.angel.sonora.core.domain.model.HeadphonesAdvice
import dev.angel.sonora.core.domain.model.HeadphonesLink
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.HeadphonesAdviceNote
import dev.angel.sonora.core.ui.component.SectionHeader
import dev.angel.sonora.core.ui.component.rememberHeadphonesAccess
import dev.angel.sonora.core.ui.format.bluetoothCodecText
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
    val quality by viewModel.quality.collectAsStateWithLifecycle()
    val access = rememberHeadphonesAccess(onAnswer = viewModel::refresh, prepareLink = viewModel::prepareLink)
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
                }
            }
            HeadphonesAdvice.of(route, lossless = true)?.let { advice ->
                item(key = "advice") {
                    HeadphonesAdviceNote(
                        advice,
                        route,
                        access,
                        onUseBest = viewModel::useBestCodec,
                        modifier = Modifier.padding(horizontal = Dimens.ScreenPadding).padding(top = 12.dp),
                    )
                }
            }
            if (route.link == HeadphonesLink.LINKED) {
                item { SectionHeader(stringResource(SettingsR.string.headphones_quality)) }
                item(key = "quality") { QualityChoice(quality, onChoose = viewModel::setQuality, onUnlink = viewModel::unlink) }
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
                                        headphones.best?.let { stringResource(SettingsR.string.headphones_max, bluetoothCodecText(it)) }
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

/** Qué pedirles a los audífonos vinculados en cada conexión. */
@Composable
private fun QualityChoice(selected: BluetoothQuality, onChoose: (BluetoothQuality) -> Unit, onUnlink: () -> Unit) {
    GlassCard {
        BluetoothQuality.entries.forEach { quality ->
            val (title, description) = when (quality) {
                BluetoothQuality.MAX -> SettingsR.string.headphones_quality_max to SettingsR.string.headphones_quality_max_desc
                BluetoothQuality.STEADY -> SettingsR.string.headphones_quality_steady to SettingsR.string.headphones_quality_steady_desc
                BluetoothQuality.SYSTEM -> SettingsR.string.headphones_quality_system to SettingsR.string.headphones_quality_system_desc
            }
            ListItem(
                headlineContent = { Text(stringResource(title)) },
                supportingContent = { Text(stringResource(description)) },
                leadingContent = { RadioButton(selected = quality == selected, onClick = null) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.selectable(selected = quality == selected, role = Role.RadioButton) { onChoose(quality) },
            )
        }
        TextButton(onClick = onUnlink, modifier = Modifier.padding(horizontal = 8.dp)) {
            Text(stringResource(SettingsR.string.headphones_unlink))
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
        // Vinculándolos se sabe al momento; donde Android no lo ofrece, hay que volver a conectarlos.
        if (route.link == HeadphonesLink.NONE && !route.codecsNeedPermission) Hint(stringResource(SettingsR.string.headphones_unknown))
        return
    }
    inUse?.let { InfoRow(stringResource(SettingsR.string.headphones_in_use), bluetoothCodecText(it)) }
    best?.let { InfoRow(stringResource(SettingsR.string.headphones_best), bluetoothCodecText(it.copy(fixedKbps = null))) }
    val also = headphones.capabilities.filterNot { it.kind == best?.kind }
    if (also.isNotEmpty()) InfoRow(stringResource(SettingsR.string.headphones_also), also.joinToString { it.kind.displayName })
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
