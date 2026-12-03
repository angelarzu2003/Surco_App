package dev.angel.sonora.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import dev.angel.sonora.core.domain.model.LyricsSource
import dev.angel.sonora.feature.settings.R as SettingsR

/** Fuentes de letras: cuáles se usan y en qué orden. Las apagadas quedan al final. */
@Composable
internal fun LyricsSettings(enabled: List<LyricsSource>, onChange: (List<LyricsSource>) -> Unit) {
    val rows = enabled + LyricsSource.ONLINE.filterNot { it in enabled }
    rows.forEach { source ->
        val index = enabled.indexOf(source)
        val on = index >= 0
        ListItem(
            headlineContent = { Text(stringResource(nameOf(source))) },
            supportingContent = { Text(stringResource(descriptionOf(source))) },
            trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (index > 0) {
                        IconButton(onClick = { onChange(movedUp(enabled, index)) }) {
                            Icon(Icons.Rounded.ArrowUpward, stringResource(SettingsR.string.lyrics_source_up))
                        }
                    }
                    Switch(checked = on, onCheckedChange = null)
                }
            },
            colors = TransparentItem,
            modifier = Modifier.clickable(role = Role.Switch) { onChange(if (on) enabled - source else enabled + source) },
        )
    }
}

internal fun movedUp(list: List<LyricsSource>, index: Int): List<LyricsSource> =
    list.toMutableList().apply { add(index - 1, removeAt(index)) }

private fun nameOf(source: LyricsSource): Int = when (source) {
    LyricsSource.LYRICS_PLUS -> SettingsR.string.settings_lyrics_plus
    else -> SettingsR.string.settings_lyrics_lrclib
}

private fun descriptionOf(source: LyricsSource): Int = when (source) {
    LyricsSource.LYRICS_PLUS -> SettingsR.string.settings_lyrics_plus_desc
    else -> SettingsR.string.settings_lyrics_lrclib_desc
}
