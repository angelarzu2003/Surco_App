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
 * Estado del dispositivo (plan, Seguridad: "Inyección en tiempo de ejecución… o dispositivo rooteado"). Root o un
 * framework de inyección no bloquean la app (el teléfono es tuyo): solo apagan las funciones que usan credenciales. Una
 * copia modificada (otra firma) o la versión de producción con un depurador sí se bloquean ([blocked], ADR 0041).
 */
data class IntegrityReport(
    val signature: SignatureState,
    val rooted: Boolean,
    /** Frida, Xposed u otro framework de inyección cargado en el proceso. */
    val hooked: Boolean,
    /** Huella SHA-256 del certificado con que está firmada esta instalación (hex). */
    val certSha256: String,
    /** La versión de producción con un depurador conectado o marcada como depurable (alguien la está desarmando). */
    val debugged: Boolean = false,
) {
    val credentialsAllowed: Boolean get() = signature != SignatureState.MISMATCH && !rooted && !hooked && !debugged

    /**
     * La app no abre: copia modificada y vuelta a firmar, o la de producción bajo un depurador. Si la huella propia no
     * se pudo leer (vacía) no se bloquea: mejor no dejar fuera a quien tiene la original por un fallo del teléfono.
     */
    val blocked: Boolean get() = (signature == SignatureState.MISMATCH && certSha256.isNotBlank()) || debugged
}

interface DeviceIntegrity {
    val report: IntegrityReport
}
