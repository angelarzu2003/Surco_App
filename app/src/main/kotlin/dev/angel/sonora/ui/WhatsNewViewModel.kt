package dev.angel.sonora.ui

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.R
import dev.angel.sonora.core.ui.component.SonoraSheet
import dev.angel.sonora.core.ui.glass.GlassCard
import dev.angel.sonora.core.ui.glass.LiquidButton
import dev.angel.sonora.core.ui.theme.Dimens
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * "Novedades de Surco 3.0": una sola vez, al abrir la app ya actualizada (quien la instala de cero no la ve: para esa
 * persona todo es nuevo). Pedido del dueño (20/12, bloque 4 de la 3.0).
 */
@HiltViewModel
class WhatsNewViewModel @Inject constructor(@ApplicationContext context: Context) : ViewModel() {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _show = MutableStateFlow(false)
    val show: StateFlow<Boolean> = _show.asStateFlow()

    init {
        if (prefs.getString(KEY_SEEN, null) != EDITION) {
            val info = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
            val updated = info != null && info.lastUpdateTime > info.firstInstallTime
            if (updated) _show.value = true else markSeen()
        }
    }

    fun done() {
        markSeen()
        _show.value = false
    }

    private fun markSeen() = prefs.edit { putString(KEY_SEEN, EDITION) }

    private companion object {
        const val PREFS = "novedades"
        const val KEY_SEEN = "vista"

        /** Cambiarlo hace que se vuelva a mostrar (con los textos nuevos) a quien actualice. */
        const val EDITION = "3.0"
    }
}

private data class WhatsNewItem(val icon: ImageVector, @StringRes val title: Int, @StringRes val text: Int)

private val ITEMS = listOf(
    WhatsNewItem(Icons.Rounded.MusicNote, R.string.whats_new_music_title, R.string.whats_new_music_text),
    WhatsNewItem(Icons.Rounded.Bolt, R.string.whats_new_fast_title, R.string.whats_new_fast_text),
    WhatsNewItem(Icons.Rounded.Palette, R.string.whats_new_player_title, R.string.whats_new_player_text),
    WhatsNewItem(Icons.Rounded.BugReport, R.string.whats_new_reports_title, R.string.whats_new_reports_text),
)

/** La hoja de novedades: el contenido en una tarjeta (sin vidrio, es contenido) y el botón de vidrio para seguir. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WhatsNewSheet(viewModel: WhatsNewViewModel = hiltViewModel()) {
    val show by viewModel.show.collectAsStateWithLifecycle()
    if (!show) return
    SonoraSheet(onDismissRequest = viewModel::done, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                stringResource(R.string.whats_new_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = Dimens.ScreenPadding),
            )
            Text(
                stringResource(R.string.whats_new_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp),
            )
            Spacer(Modifier.height(8.dp))
            GlassCard {
                ITEMS.forEach { item -> WhatsNewRow(item) }
            }
            Spacer(Modifier.height(20.dp))
            LiquidButton(onClick = viewModel::done, tint = MaterialTheme.colorScheme.primary) {
                Text(stringResource(R.string.whats_new_start), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun WhatsNewRow(item: WhatsNewItem) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(item.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
        Column {
            Text(stringResource(item.title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                stringResource(item.text),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
