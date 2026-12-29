package dev.angel.sonora.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.ServiceHealth
import dev.angel.sonora.core.domain.streaming.ProviderDiagnostics
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** Solo "En línea" o "Con problemas" por servicio ([ServiceHealth]); planes, servidores y claves no se muestran. */
@HiltViewModel
class ServiceStatusViewModel @Inject constructor(diagnostics: ProviderDiagnostics) : ViewModel(screenScope()) {
    /** null mientras carga. */
    val services: StateFlow<List<ServiceHealth.Service>?> = diagnostics.observe()
        .map(ServiceHealth::services)
        .keepTrying()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
