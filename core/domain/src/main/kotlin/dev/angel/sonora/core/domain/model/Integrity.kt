package dev.angel.sonora.core.domain.model

/** Firma del APK comparada con la huella esperada de la versión de producción. */
enum class SignatureState {
    VERIFIED,

    /** La firma no es la esperada: APK modificado y vuelto a firmar. */
    MISMATCH,

    /** Esta compilación no tiene huella esperada (versiones de prueba). */
    NOT_CONFIGURED,
}

/**
 * Estado del dispositivo (plan, Seguridad: "Inyección en tiempo de ejecución… o dispositivo rooteado"). No bloquea la
 * app (es tuya): solo apaga las funciones que usan credenciales (servicio yt-dlp con token, client_id de Jamendo).
 */
data class IntegrityReport(
    val signature: SignatureState,
    val rooted: Boolean,
    /** Frida, Xposed u otro framework de inyección cargado en el proceso. */
    val hooked: Boolean,
    /** Huella SHA-256 del certificado con que está firmada esta instalación (hex). */
    val certSha256: String,
) {
    val credentialsAllowed: Boolean get() = signature != SignatureState.MISMATCH && !rooted && !hooked
}

interface DeviceIntegrity {
    val report: IntegrityReport
}
