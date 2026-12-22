package dev.angel.sonora.ui

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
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
import dev.angel.sonora.feature.report.ProcessExits
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** La marca del teléfono, para dar los pasos que sirven en ella (cada fabricante esconde el ajuste en otro lado). */
enum class PhoneBrand(@StringRes val steps: Int) {
    VIVO(R.string.background_cut_steps_vivo),
    XIAOMI(R.string.background_cut_steps_xiaomi),
    SAMSUNG(R.string.background_cut_steps_samsung),
    HUAWEI(R.string.background_cut_steps_huawei),
    OPPO(R.string.background_cut_steps_oppo),
    OTHER(R.string.background_cut_steps_other),
    ;

    companion object {
        fun of(manufacturer: String): PhoneBrand {
            val name = manufacturer.lowercase(Locale.ROOT)
            return when {
                name in setOf("vivo", "iqoo") -> VIVO
                name in setOf("xiaomi", "redmi", "poco") -> XIAOMI
                name == "samsung" -> SAMSUNG
                name in setOf("huawei", "honor") -> HUAWEI
                name in setOf("oppo", "realme", "oneplus") -> OPPO
                else -> OTHER
            }
        }
    }
}

/** Qué aviso mostrar: el de la primera vez o el de "Android cerró Surco mientras sonaba". */
sealed interface BackgroundPrompt {
    data object FirstTime : BackgroundPrompt

    data class Cut(val brand: PhoneBrand, val restricted: Boolean, val minutesAgo: Long) : BackgroundPrompt
}

/**
 * Teléfonos como el Vivo cierran las apps en segundo plano aunque estén sonando (la música se corta con la pantalla
 * apagada). La primera vez que algo suena, si Android puede cortar la app, se ofrece dejarla funcionar en segundo plano.
 * Y cada vez que Android (o el limpiador del teléfono) la cierra con la música sonando, al abrirla se avisa qué pasó,
 * con los pasos para la marca del teléfono y un botón para seguir donde iba (3.0, bloque 1: que nunca se pare la música).
 */
@HiltViewModel
class BackgroundPlayViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val playback: PlaybackController,
) : ViewModel() {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _prompt = MutableStateFlow<BackgroundPrompt?>(null)
    val prompt: StateFlow<BackgroundPrompt?> = _prompt.asStateFlow()

    init {
        viewModelScope.launch {
            val cut = withContext(Dispatchers.IO) {
                ProcessExits.cutWhilePlaying(ProcessExits.recent(context), prefs.getLong(KEY_LAST_CUT, 0L))
            }
            if (cut != null) {
                prefs.edit { putLong(KEY_LAST_CUT, cut.atMs) }
                val minutes = (System.currentTimeMillis() - cut.atMs).coerceAtLeast(0L) / MINUTE_MS
                _prompt.value = BackgroundPrompt.Cut(PhoneBrand.of(Build.MANUFACTURER), !unrestricted(), minutes)
                return@launch
            }
            if (prefs.getBoolean(KEY_ASKED, false) || unrestricted()) return@launch
            playback.state.first { it.isPlaying }
            // Se revisa otra vez: pudo darse el permiso desde Ajustes mientras tanto.
            if (!unrestricted()) _prompt.value = BackgroundPrompt.FirstTime
        }
    }

    private fun unrestricted(): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) != false

    fun allow(launch: (Intent) -> Unit) {
        done()
        launch(requestIntent())
    }

    /** Lo que sirve tras un corte: el cuadro de la batería si falta, si no la página de Surco en Ajustes. */
    fun openSettings(launch: (Intent) -> Unit) {
        done()
        launch(if (unrestricted()) appSettingsIntent() else requestIntent())
    }

    /** Sigue donde iba: la cola ya volvió en pausa al abrir la app. */
    fun resume() {
        done()
        val state = playback.state.value
        if (state.current != null && !state.showsPause) playback.togglePlayPause()
    }

    fun done() {
        prefs.edit { putBoolean(KEY_ASKED, true) }
        _prompt.value = null
    }

    @SuppressLint("BatteryLife") // Un reproductor de música es justo el caso que Android permite (y no está en Play).
    private fun requestIntent() =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${context.packageName}".toUri())

    private fun appSettingsIntent() = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())

    private companion object {
        const val PREFS = "segundo_plano"
        const val KEY_ASKED = "preguntado"
        const val KEY_LAST_CUT = "ultimo_corte"
        const val MINUTE_MS = 60_000L
    }
}

/** El aviso de segundo plano: el de la primera vez o el de después de un corte. */
@Composable
internal fun BackgroundPlayDialog(viewModel: BackgroundPlayViewModel = hiltViewModel()) {
    val prompt by viewModel.prompt.collectAsStateWithLifecycle()
    val context = LocalContext.current
    when (val shown = prompt) {
        null -> Unit

        BackgroundPrompt.FirstTime -> FirstTimeDialog(
            onAllow = { viewModel.allow { intent -> context.openOrAppSettings(intent) } },
            onLater = viewModel::done,
        )

        is BackgroundPrompt.Cut -> CutDialog(
            cut = shown,
            onResume = viewModel::resume,
            onSettings = { viewModel.openSettings { intent -> context.openOrAppSettings(intent) } },
            onClose = viewModel::done,
        )
    }
}

/** "Que la música no se corte": una vez, al sonar lo primero, si Android puede cerrar la app en segundo plano. */
@Composable
private fun FirstTimeDialog(onAllow: () -> Unit, onLater: () -> Unit) {
    SonoraDialog(
        onDismissRequest = onLater,
        title = { Text(stringResource(R.string.background_play_title)) },
        text = { Text(stringResource(R.string.background_play_message)) },
        confirmButton = { TextButton(onClick = onAllow) { Text(stringResource(R.string.background_play_allow)) } },
        dismissButton = { TextButton(onClick = onLater) { Text(stringResource(R.string.background_play_later)) } },
    )
}

/** "La música se cortó": qué pasó, los pasos para esta marca y seguir donde iba. */
@Composable
private fun CutDialog(cut: BackgroundPrompt.Cut, onResume: () -> Unit, onSettings: () -> Unit, onClose: () -> Unit) {
    SonoraDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.background_cut_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.background_cut_message))
                Text(stringResource(cut.brand.steps), style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { TextButton(onClick = onResume) { Text(stringResource(R.string.background_cut_resume)) } },
        dismissButton = {
            Row {
                TextButton(onClick = onSettings) {
                    Text(stringResource(if (cut.restricted) R.string.background_play_allow else R.string.background_cut_settings))
                }
                TextButton(onClick = onClose) { Text(stringResource(R.string.background_cut_close)) }
            }
        },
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
