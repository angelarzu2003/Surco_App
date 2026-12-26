package dev.angel.sonora.feature.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.glass.GlassCard
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.glass.TopBarTitle
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.settings.R as SettingsR

/** Una sección del aviso: título y texto. */
private class PrivacySection(@param:StringRes val title: Int, @param:StringRes val body: Int)

private val SECTIONS = listOf(
    PrivacySection(SettingsR.string.privacy_who_title, SettingsR.string.privacy_who_body),
    PrivacySection(SettingsR.string.privacy_not_title, SettingsR.string.privacy_not_body),
    PrivacySection(SettingsR.string.privacy_device_title, SettingsR.string.privacy_device_body),
    PrivacySection(SettingsR.string.privacy_folder_title, SettingsR.string.privacy_folder_body),
    PrivacySection(SettingsR.string.privacy_online_title, SettingsR.string.privacy_online_body),
    PrivacySection(SettingsR.string.privacy_permissions_title, SettingsR.string.privacy_permissions_body),
    PrivacySection(SettingsR.string.privacy_crash_title, SettingsR.string.privacy_crash_body),
    PrivacySection(SettingsR.string.privacy_retention_title, SettingsR.string.privacy_retention_body),
    PrivacySection(SettingsR.string.privacy_rights_title, SettingsR.string.privacy_rights_body),
    PrivacySection(SettingsR.string.privacy_kids_title, SettingsR.string.privacy_kids_body),
    PrivacySection(SettingsR.string.privacy_security_title, SettingsR.string.privacy_security_body),
    PrivacySection(SettingsR.string.privacy_changes_title, SettingsR.string.privacy_changes_body),
    PrivacySection(SettingsR.string.privacy_contact_title, SettingsR.string.privacy_contact_body),
)

/** Al final, en letra chica: de quién son las marcas y con qué piezas está hecha la app. */
private val SMALL_PRINT = listOf(SettingsR.string.privacy_trademarks, SettingsR.string.privacy_free_software)

/**
 * Aviso de privacidad (Ajustes → al final): qué datos usa Surco, para qué, con quién se conecta y cómo borrarlos.
 * El texto vive en `privacy.xml`; los títulos se anuncian como encabezados para moverse por secciones con TalkBack.
 *
 * Las licencias de las piezas de terceros ya no tienen pantalla (las quitó el dueño el 25/12): la GPL, la Apache y las
 * demás piden entregarlas con la app, así que van en `assets/licencias-de-terceros.txt` y aquí solo se dice dónde están.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacyRoute(onBack: () -> Unit) {
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            SonoraTopBar(
                title = { TopBarTitle(stringResource(SettingsR.string.privacy_title)) },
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
            item(key = "summary") {
                GlassCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(SettingsR.string.privacy_summary), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(SettingsR.string.privacy_updated),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            items(SECTIONS, key = { it.title }) { section ->
                Column(
                    Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        stringResource(section.title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        stringResource(section.body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(SMALL_PRINT, key = { it }) { text ->
                Text(
                    stringResource(text),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = Dimens.ScreenPadding, end = Dimens.ScreenPadding, top = 4.dp),
                )
            }
        }
    }
}
