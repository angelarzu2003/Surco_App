package dev.angel.sonora.engine.streaming.provider

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.model.DeviceIntegrity
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.repository.SettingsRepository
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/**
 * Ajustes de streaming vigentes (DataStore los mantiene en memoria, leerlos es barato). Si el dispositivo no es de
 * confianza (APK modificado, root o inyección), se entregan sin credenciales: el servicio yt-dlp y Jamendo quedan
 * apagados en toda la app sin que cada proveedor tenga que revisarlo (plan, Seguridad).
 */
class CurrentSettings internal constructor(
    private val repository: SettingsRepository,
    private val integrity: DeviceIntegrity,
    private val config: StreamingConfig,
    dispatcher: CoroutineDispatcher,
) {
    @Inject constructor(repository: SettingsRepository, integrity: DeviceIntegrity, config: StreamingConfig) :
        this(repository, integrity, config, Dispatchers.Default)

    constructor(repository: SettingsRepository, integrity: DeviceIntegrity) : this(repository, integrity, StreamingConfig())

    /** En segundo plano: la primera revisión de integridad lee archivos del sistema y no debe trabar la pantalla. */
    val flow: Flow<StreamingSettings> = repository.settings
        .map { withoutCredentialsIfUntrusted(it.streaming) }
        .distinctUntilChanged()
        .flowOn(dispatcher)

    private fun withoutCredentialsIfUntrusted(settings: StreamingSettings): StreamingSettings = if (integrity.report.credentialsAllowed) {
        // Jamendo viene con su client_id; el escrito en Ajustes tiene prioridad.
        settings.copy(
            jamendoClientId = settings.jamendoClientId.ifBlank { config.jamendoBuiltInClientId },
            ownedFlacCatalogUrl = settings.ownedFlacCatalogUrl.ifBlank { config.ownedFlacCatalogUrl },
        )
    } else {
        settings.copy(
            ownedFlacCatalogUrl = settings.ownedFlacCatalogUrl.ifBlank { config.ownedFlacCatalogUrl },
            ytDlpUrl = "",
            ytDlpToken = "",
            jamendoClientId = "",
            acoustIdKey = "",
        )
    }

    suspend fun get(): StreamingSettings = flow.first()
}
