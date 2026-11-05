package dev.angel.sonora.feature.settings

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.format.joinSubtitle
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.glass.TopBarTitle
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.settings.R as SettingsR

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LicensesRoute(onBack: () -> Unit) {
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            SonoraTopBar(
                title = { TopBarTitle(stringResource(SettingsR.string.settings_licenses)) },
                navigationIcon = {
                    LiquidIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), onClick = onBack)
                },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = LocalFloatingBarsPadding.current + 24.dp),
        ) {
            item(key = "note") {
                Text(
                    stringResource(SettingsR.string.licenses_note),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp),
                )
            }
            items(OPEN_SOURCE, key = { it.name }) { item ->
                ListItem(
                    headlineContent = { Text(item.name) },
                    supportingContent = { Text(joinSubtitle(item.license, item.url)) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
            }
        }
    }
}
