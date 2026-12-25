package dev.angel.sonora.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.AudioEffectsSettings
import dev.angel.sonora.core.domain.model.EqPreset
import dev.angel.sonora.core.domain.repository.SettingsRepository
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class EqualizerViewModel @Inject constructor(private val settings: SettingsRepository) : ViewModel(screenScope()) {
    val audio: StateFlow<AudioEffectsSettings> = settings.settings.map { it.audio }
        .keepTrying()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), AudioEffectsSettings())

    fun setEnabled(enabled: Boolean) = update { it.copy(equalizerEnabled = enabled) }

    fun choosePreset(preset: EqPreset) = update { current ->
        if (preset == EqPreset.CUSTOM) current.copy(preset = preset) else current.copy(preset = preset, gainsDb = preset.gainsDb)
    }

    /** Mover una banda pasa a "Personalizado" conservando el resto de las ganancias. */
    fun setBand(band: Int, gainDb: Float) = update { current ->
        current.copy(preset = EqPreset.CUSTOM, gainsDb = current.gainsDb.toMutableList().also { it[band] = gainDb.snap() })
    }

    fun setPreamp(gainDb: Float) = update { it.copy(preampDb = gainDb.snap()) }

    fun reset() = update { it.copy(preset = EqPreset.FLAT, gainsDb = EqPreset.FLAT.gainsDb, preampDb = 0f) }

    private fun update(transform: (AudioEffectsSettings) -> AudioEffectsSettings) {
        viewModelScope.launch { settings.updateAudio(transform) }
    }

    /** Pasos de medio dB: suficiente para el oído y evita valores raros como 3.4732. */
    private fun Float.snap(): Float = (this * 2).roundToInt() / 2f

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
