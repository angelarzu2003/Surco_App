package dev.angel.sonora.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.model.ServiceHealth
import dev.angel.sonora.core.domain.repository.Diagnostics
import dev.angel.sonora.core.domain.streaming.ProviderDiagnostics
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** Solo "En línea" o "Con problemas" por servicio ([ServiceHealth]); planes, servidores y claves no se muestran. */
@HiltViewModel
class ServiceStatusViewModel @Inject constructor(diagnostics: ProviderDiagnostics, private val log: Diagnostics) : ViewModel() {
    /** null mientras carga. */
    val services: StateFlow<List<ServiceHealth.Service>?> = diagnostics.observe()
        .map(ServiceHealth::services)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /** El registro de diagnóstico (Ajustes → Acerca de → Estado del servicio). */
    val logEnabled: StateFlow<Boolean> = log.enabled

    fun setLogEnabled(enabled: Boolean) = log.setEnabled(enabled)

    /** El registro completo para compartir o guardar; null si está vacío. */
    suspend fun logText(): String? = log.text()

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
