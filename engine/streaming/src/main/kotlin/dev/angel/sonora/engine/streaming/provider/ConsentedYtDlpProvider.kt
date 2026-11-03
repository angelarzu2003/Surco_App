package dev.angel.sonora.engine.streaming.provider

import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.streaming.SourceProvider
import javax.inject.Inject

/**
 * El Plan B con la decisión del usuario: su servicio propio siempre cuenta, pero los servidores de voluntarios (que ven
 * qué canción se pide) solo si no los apagó en Ajustes.
 */
class ConsentedYtDlpProvider @Inject constructor(private val provider: YtDlpProvider) : SourceProvider by provider {
    override fun isEnabled(settings: StreamingSettings): Boolean =
        provider.isEnabled(settings) && (settings.ytDlpUrl.isNotBlank() || settings.publicServersAllowed)
}
