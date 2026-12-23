package dev.angel.sonora.core.domain.diagnostics

import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.TimeoutCancellationException

/**
 * Para dejar rastro de lo que la app resuelve sola. Muchas partes atrapan un error y siguen ("si no hay portada, sin
 * portada"): está bien para quien escucha, pero así un fallo puede durar meses sin que nadie lo vea. Con [note] queda
 * anotado con su código y se cuenta cuántas veces pasó, sin molestar en la pantalla.
 *
 * Es global a propósito: quien atrapa el error suele ser una función suelta o una clase pequeña, y pasarles el registro
 * a todas solo para esto las complicaría. La app pone [sink] al arrancar; en las pruebas, sin él, no hace nada.
 */
object Faults {
    fun interface Sink {
        fun note(what: ErrorCode, error: Throwable?, detail: String?)
    }

    @Volatile var sink: Sink? = null

    /** [detail] es para lo que no trae error (una medida); nunca lleva canciones, búsquedas ni direcciones. */
    fun note(what: ErrorCode, error: Throwable? = null, detail: String? = null) {
        if (error == null || !isCancellation(error)) sink?.note(what, error, detail)
    }

    /** Cancelar no es fallar: se cambió de pantalla o de canción. OkHttp lo cuenta como un error de red más. */
    private fun isCancellation(error: Throwable): Boolean = when (error) {
        is TimeoutCancellationException, is SocketTimeoutException -> false
        is CancellationException, is InterruptedException -> true
        is InterruptedIOException -> error.message != "timeout"
        is IOException -> error.message == "Canceled"
        else -> false
    }
}
