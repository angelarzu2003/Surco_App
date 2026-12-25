package dev.angel.sonora.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.SupportSummary
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.ServiceHealth
import dev.angel.sonora.core.domain.repository.AppNotes
import dev.angel.sonora.core.domain.repository.Diagnostics
import dev.angel.sonora.core.domain.repository.ProblemLog
import dev.angel.sonora.core.domain.repository.SelfCheck
import dev.angel.sonora.core.domain.streaming.ProviderDiagnostics
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** Solo "En línea" o "Con problemas" por servicio ([ServiceHealth]); planes, servidores y claves no se muestran. */
@HiltViewModel
class ServiceStatusViewModel @Inject constructor(
    diagnostics: ProviderDiagnostics,
    private val log: Diagnostics,
    private val problems: ProblemLog,
    private val notes: AppNotes,
    private val selfCheck: SelfCheck,
) : ViewModel(screenScope()) {
    /** null mientras carga. */
    val services: StateFlow<List<ServiceHealth.Service>?> = diagnostics.observe()
        .map(ServiceHealth::services)
        .keepTrying()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /** El registro de diagnóstico (Ajustes → Acerca de → Estado del servicio). */
    val logEnabled: StateFlow<Boolean> = log.enabled

    fun setLogEnabled(enabled: Boolean) = log.setEnabled(enabled)

    /** El registro completo para compartir o guardar, con el resumen de fallos al principio; null si está vacío. */
    suspend fun logText(): String? {
        val text = log.text() ?: return null
        val summary = SupportSummary.text(
            title = "REGISTRO DE SURCO",
            report = null,
            notes = SupportSummary.Notes(problems.counts(), problems.recent(), selfCheck.last(), notes.sessions()),
            time = { SimpleDateFormat("dd/MM HH:mm:ss", Locale.ROOT).format(Date(it)) },
        )
        return "$summary\n$text"
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
