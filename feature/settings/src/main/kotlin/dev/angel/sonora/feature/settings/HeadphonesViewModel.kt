package dev.angel.sonora.feature.settings

import android.content.IntentSender
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.AudioRoute
import dev.angel.sonora.core.domain.model.BluetoothQuality
import dev.angel.sonora.core.domain.model.Headphones
import dev.angel.sonora.core.domain.playback.AudioRouteMonitor
import dev.angel.sonora.core.domain.repository.SettingsRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** "Tus audífonos": los que están conectados y los que ya se conectaron, con el códec que usan y lo máximo que pueden. */
@HiltViewModel
class HeadphonesViewModel @Inject constructor(private val monitor: AudioRouteMonitor, private val settings: SettingsRepository) :
    ViewModel(screenScope()) {
    val route: StateFlow<AudioRoute> = monitor.route
    val known: StateFlow<List<Headphones>> = monitor.knownHeadphones

    /** Qué pedirles a los vinculados cada vez que se conectan. */
    val quality: StateFlow<BluetoothQuality> = settings.settings.map { it.audio.bluetoothQuality }
        .keepTrying()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), BluetoothQuality.MAX)

    /** Al entrar, al volver a la pantalla y tras conceder el permiso. */
    fun refresh() = monitor.refresh()

    suspend fun prepareLink(): IntentSender? = monitor.linkHeadphones()

    fun unlink() = monitor.unlinkHeadphones()

    fun useBestCodec() = monitor.askBestCodec()

    /** El cambio llega a los audífonos en cuanto se guarda: el monitor sigue este ajuste. */
    fun setQuality(quality: BluetoothQuality) {
        viewModelScope.launch { settings.updateAudio { it.copy(bluetoothQuality = quality) } }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
