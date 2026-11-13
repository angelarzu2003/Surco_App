package dev.angel.sonora.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.model.DeviceIntegrity
import dev.angel.sonora.core.domain.model.IntegrityReport
import dev.angel.sonora.core.domain.model.ProviderStatus
import dev.angel.sonora.core.domain.streaming.ProviderDiagnostics
import dev.angel.sonora.core.domain.streaming.StartupEntry
import dev.angel.sonora.core.domain.streaming.StartupLog
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive

@HiltViewModel
class DiagnosticsViewModel @Inject constructor(diagnostics: ProviderDiagnostics, integrity: DeviceIntegrity, startupLog: StartupLog) :
    ViewModel() {
    /** null mientras carga. */
    val statuses: StateFlow<List<ProviderStatus>?> = diagnostics.observe()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /** Firma, root y frameworks de inyección; se calcula una vez (lee archivos del sistema) fuera del hilo principal. */
    val integrity: StateFlow<IntegrityReport?> = flow { emit(integrity.report) }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /**
     * Cuánto tardaron en sonar las últimas canciones en línea (la más reciente primero). Se relee cada poco mientras la
     * pantalla está abierta: así se puede tocar una canción, volver aquí y ver su tiempo sin mandar un reporte.
     */
    val startups: StateFlow<List<StartupEntry>> = flow {
        while (currentCoroutineContext().isActive) {
            emit(startupLog.recent())
            delay(REFRESH_MS)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        const val REFRESH_MS = 2_000L
    }
}
