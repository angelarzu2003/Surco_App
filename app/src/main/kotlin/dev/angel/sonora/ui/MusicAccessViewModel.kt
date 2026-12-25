package dev.angel.sonora.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.R
import dev.angel.sonora.core.database.dao.TrackDao
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.repository.LibraryScanner
import dev.angel.sonora.core.ui.component.SonoraDialog
import dev.angel.sonora.core.ui.folders.rememberPhoneAccessRequest
import dev.angel.sonora.feature.player.PlayerViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Al actualizar desde la 1.8.x, Android le puede quitar a la app el permiso "Música y audio" aunque el usuario lo
 * hubiera dado (comprobado en el emulador, 1.8.6 → 2.0.2). Las canciones del teléfono siguen en la biblioteca (el
 * escaneo no las borra sin permiso) pero no suenan. Si falta el permiso y hay canciones que lo necesitan, se pide de
 * nuevo con una explicación; "Ahora no" no vuelve a preguntar hasta la próxima vez que se abra la app o falle una canción.
 */
@HiltViewModel
class MusicAccessViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val tracks: TrackDao,
    private val scanner: LibraryScanner,
) : ViewModel(screenScope()) {

    private val _lost = MutableStateFlow(false)
    val lost: StateFlow<Boolean> = _lost.asStateFlow()

    private var dismissed = false

    init {
        check()
    }

    /** Vuelve a mirar: al abrir y cuando falla una canción. */
    fun check(afterError: Boolean = false) {
        if (afterError) dismissed = false
        viewModelScope.launch {
            _lost.value = !dismissed && !granted() && tracks.phoneTrackCount() > 0
        }
    }

    fun dismiss() {
        dismissed = true
        _lost.value = false
    }

    /** Dijera lo que dijera: si lo dio, el escaneo vuelve a ver la música del teléfono. */
    fun onAnswered() {
        _lost.value = false
        viewModelScope.launch {
            if (granted()) scanner.scan() else dismissed = true
        }
    }

    private fun granted(): Boolean = ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED

    private companion object {
        val audioPermission: String = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }
}

@Composable
internal fun MusicAccessLost(player: PlayerViewModel, viewModel: MusicAccessViewModel = hiltViewModel()) {
    val lost by viewModel.lost.collectAsStateWithLifecycle()
    val state by player.state.collectAsStateWithLifecycle()
    // Una canción que no pudo sonar: quizá sea por esto.
    LaunchedEffect(state.error) { if (state.error != null) viewModel.check(afterError = true) }
    // Los pasos del primer uso van antes (en una instalación nueva no hay canciones del teléfono todavía).
    val firstRun: FirstRunViewModel = hiltViewModel()
    val step by firstRun.step.collectAsStateWithLifecycle()
    if (!lost || step != FirstRunStep.Hidden) return
    val ask = rememberPhoneAccessRequest(viewModel::onAnswered)
    SonoraDialog(
        onDismissRequest = viewModel::dismiss,
        title = { Text(stringResource(R.string.music_access_lost_title)) },
        text = { Text(stringResource(R.string.music_access_lost_message)) },
        confirmButton = { TextButton(onClick = ask) { Text(stringResource(R.string.music_access_lost_allow)) } },
        dismissButton = { TextButton(onClick = viewModel::dismiss) { Text(stringResource(R.string.music_access_lost_later)) } },
    )
}
