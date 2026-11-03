package dev.angel.sonora.core.security

import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException

/**
 * El Keystore no respondió, pero eso no dice que la clave se haya perdido (arranque del teléfono, servicio ocupado…).
 * Quien la reciba no debe descartar nada: lo cifrado sigue siendo legible en cuanto el Keystore vuelva.
 */
class KeystoreUnavailableException(cause: Throwable) : IOException("El Keystore no está disponible", cause)

/**
 * Abre la clave con [open], con unos reintentos breves porque las fallas del Keystore suelen ser pasajeras. Se llama
 * fuera del hilo principal. Lanza [KeystoreUnavailableException] si sigue sin responder.
 */
fun <T> openWithKeystore(retryDelaysMs: List<Long> = KEYSTORE_RETRY_DELAYS_MS, sleep: (Long) -> Unit = Thread::sleep, open: () -> T): T {
    var last: Exception? = null
    for (delayMs in listOf(0L) + retryDelaysMs) {
        if (delayMs > 0) sleep(delayMs)
        try {
            return open()
        } catch (e: GeneralSecurityException) {
            last = e
        } catch (e: ProviderException) {
            last = e
        } catch (e: IOException) {
            last = e
        }
    }
    throw KeystoreUnavailableException(checkNotNull(last))
}

private val KEYSTORE_RETRY_DELAYS_MS = listOf(200L, 800L)
