package dev.angel.sonora.ui

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.R
import dev.angel.sonora.core.domain.playback.PlaybackController
import dev.angel.sonora.core.ui.component.SonoraDialog
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Teléfonos como el Vivo cierran las apps en segundo plano aunque estén sonando (la música se corta con la pantalla
 * apagada). La primera vez que algo suena, si Android puede cortar la app, se ofrece una sola vez dejarla funcionar en
 * segundo plano: el cuadro del sistema y, si el teléfono no lo tiene, la página de la app en Ajustes (ahí está
 * "Batería → Consumo en segundo plano").
 */
@HiltViewModel
class BackgroundPlayViewModel @Inject constructor(@ApplicationContext private val context: Context, playback: PlaybackController) :
    ViewModel() {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _show = MutableStateFlow(false)
    val show: StateFlow<Boolean> = _show.asStateFlow()

    init {
        if (!prefs.getBoolean(KEY_ASKED, false) && !unrestricted()) {
            viewModelScope.launch {
                playback.state.first { it.isPlaying }
                // Se revisa otra vez: pudo darse el permiso desde Ajustes mientras tanto.
                _show.value = !unrestricted()
            }
        }
    }

    private fun unrestricted(): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) != false

    fun allow(launch: (Intent) -> Unit) {
        done()
        launch(requestIntent())
    }

    fun done() {
        prefs.edit { putBoolean(KEY_ASKED, true) }
        _show.value = false
    }

    @SuppressLint("BatteryLife") // Un reproductor de música es justo el caso que Android permite (y no está en Play).
    private fun requestIntent() =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${context.packageName}".toUri())

    private companion object {
        const val PREFS = "segundo_plano"
        const val KEY_ASKED = "preguntado"
    }
}

/** "Que la música no se corte": una vez, al sonar lo primero, si Android puede cerrar la app en segundo plano. */
@Composable
internal fun BackgroundPlayDialog(viewModel: BackgroundPlayViewModel = hiltViewModel()) {
    val show by viewModel.show.collectAsStateWithLifecycle()
    val context = LocalContext.current
    if (!show) return
    SonoraDialog(
        onDismissRequest = viewModel::done,
        title = { Text(stringResource(R.string.background_play_title)) },
        text = { Text(stringResource(R.string.background_play_message)) },
        confirmButton = {
            TextButton(onClick = { viewModel.allow { intent -> context.openOrAppSettings(intent) } }) {
                Text(stringResource(R.string.background_play_allow))
            }
        },
        dismissButton = { TextButton(onClick = viewModel::done) { Text(stringResource(R.string.background_play_later)) } },
    )
}

/** El cuadro del sistema; si este teléfono no lo tiene, la página de la app en Ajustes. */
private fun Context.openOrAppSettings(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()))
    }
}
