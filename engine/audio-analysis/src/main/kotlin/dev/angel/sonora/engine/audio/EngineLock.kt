package dev.angel.sonora.engine.audio

import dev.angel.sonora.core.domain.model.DeviceIntegrity
import dev.angel.sonora.engine.rust.engineUnlock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Desbloquea el motor nativo con la huella del certificado con que está firmada esta instalación. Si la versión de
 * producción fue modificada y vuelta a firmar, la huella no coincide y el análisis y el índice quedan apagados.
 */
@Singleton
class EngineLock @Inject constructor(private val integrity: DeviceIntegrity) {
    private val unlocked: Boolean by lazy { engineUnlock(integrity.report.certSha256) }

    fun ensure() {
        unlocked
    }
}
