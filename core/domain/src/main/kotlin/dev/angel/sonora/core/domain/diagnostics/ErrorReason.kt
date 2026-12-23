package dev.angel.sonora.core.domain.diagnostics

import java.io.EOFException
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.util.concurrent.TimeoutException
import javax.net.ssl.SSLException
import kotlinx.coroutines.TimeoutCancellationException

/** Un error propio que ya sabe por qué pasó (p. ej. el número que contestó un servicio). */
interface ExplainedError {
    val reason: ErrorReason
}

/** Por qué falló algo: [what] en palabras y [advice] qué hacer. Va junto al [ErrorCode]: "LET-01·R02". */
enum class ErrorReason(val code: String, val what: String, val advice: String) {
    NONE("R00", "No hubo error: es algo que se midió o se revisó", "Ver el detalle"),
    NO_INTERNET("R01", "Sin internet, o no se encontró el servidor", "Revisar la red y probar otra vez"),
    TIMEOUT("R02", "La respuesta tardó demasiado", "Red lenta o servicio saturado: probar más tarde"),
    CONNECTION_CUT("R03", "La conexión se rechazó o se cortó a la mitad", "Probar otra vez o con otra red"),
    SECURE_CONNECTION("R04", "No se pudo hacer la conexión segura", "Revisar la fecha del teléfono y si la red filtra páginas"),
    FORBIDDEN("R05", "El servicio no dejó entrar (401 o 403)", "Esperar un rato; si sigue otro día, cambió el servicio: avisar"),
    NOT_FOUND("R06", "Ya no existe lo que se pidió (404 o 410)", "Suele ser contenido borrado"),
    TOO_MANY_REQUESTS("R07", "Demasiadas peticiones seguidas (429)", "Esperar unos minutos"),
    SERVICE_DOWN("R08", "El servicio está fallando (500 o más)", "Esperar: no es la app"),
    OTHER_HTTP("R09", "El servicio contestó otra cosa", "Avisar si se repite"),
    UNEXPECTED_DATA("R10", "Los datos llegaron con una forma que la app no conoce", "Si se repite, cambió el servicio: avisar"),
    NO_SPACE("R11", "No queda espacio en el teléfono", "Liberar espacio"),
    FILE_MISSING("R12", "El archivo ya no está", "Se movió o se borró fuera de la app"),
    FILE_ACCESS("R13", "No se pudo leer o escribir un archivo", "Revisar la memoria SD y el espacio"),
    DATABASE("R14", "Falló la base de datos", "Avisar: puede ser grave"),
    NO_PERMISSION("R15", "Falta un permiso", "Darlo en los ajustes de Android"),
    OUT_OF_MEMORY("R16", "No alcanzó la memoria del teléfono", "Cerrar otras apps; avisar si se repite"),
    KEY_OR_SIGNATURE("R17", "Una llave o una firma no coincide", "Avisar si se repite"),
    NO_SOURCE_LEFT("R18", "Ninguna fuente tiene la canción", "Probar otra versión de la canción"),
    SONG_UNAVAILABLE("R19", "La canción está borrada o bloqueada en el país", "Probar otra versión de la canción"),
    BUG("R20", "Falla del código de Surco", "Avisar siempre: hay que corregirla"),
    OTHER("R99", "Otra razón", "Ver el detalle"),
    ;

    companion object {
        private const val MAX_DEPTH = 6
        private const val UNAUTHORIZED = 401
        private const val DENIED = 403
        private const val MISSING = 404
        private const val GONE = 410
        private const val TOO_MANY = 429
        private const val SERVER = 500
        private val NO_SPACE_TEXT = Regex("ENOSPC|no space left", RegexOption.IGNORE_CASE)

        /** NewPipe, cuando YouTube contesta su página "Sorry…": bloqueó por un rato esta conexión. */
        private const val WEB_PAGE_TEXT = "Got HTML document"
        private val DATABASE_CLASSES = setOf("android.database.SQLException", "android.database.CursorWindowAllocationException")

        fun of(code: String): ErrorReason? = entries.firstOrNull { it.code == code }

        /** Lo que quiere decir el número que contestó un servicio. */
        fun ofHttp(status: Int): ErrorReason = when {
            status == UNAUTHORIZED || status == DENIED -> FORBIDDEN
            status == MISSING || status == GONE -> NOT_FOUND
            status == TOO_MANY -> TOO_MANY_REQUESTS
            status >= SERVER -> SERVICE_DOWN
            else -> OTHER_HTTP
        }

        /**
         * El porqué de [error]. Muchos errores envuelven al verdadero ("Source error" por fuera, "sin internet" por
         * dentro): se mira cada causa y gana la más precisa; las generales solo cuentan si no hay otra.
         */
        fun of(error: Throwable?): ErrorReason {
            if (error == null) return NONE
            val chain = generateSequence(error) { it.cause }.take(MAX_DEPTH).toList()
            return chain.firstNotNullOfOrNull(::precise) ?: chain.firstNotNullOfOrNull(::general) ?: OTHER
        }

        private fun precise(error: Throwable): ErrorReason? = when (error) {
            is ExplainedError -> error.reason

            is OutOfMemoryError -> OUT_OF_MEMORY

            is SecurityException -> NO_PERMISSION

            is GeneralSecurityException, is ProviderException -> KEY_OR_SIGNATURE

            is FileNotFoundException -> if (error.isNoSpace()) NO_SPACE else FILE_MISSING

            else -> network(error) ?: when {
                error.isNoSpace() -> NO_SPACE
                error.isDatabase() -> DATABASE
                error.message?.contains(WEB_PAGE_TEXT) == true -> FORBIDDEN
                else -> null
            }
        }

        private fun network(error: Throwable): ErrorReason? = when (error) {
            is UnknownHostException, is NoRouteToHostException -> NO_INTERNET

            is SocketTimeoutException, is TimeoutException, is TimeoutCancellationException -> TIMEOUT

            is SSLException -> SECURE_CONNECTION

            is ConnectException, is SocketException, is EOFException -> CONNECTION_CUT

            // OkHttp avisa así que se acabó el tiempo de toda la llamada.
            is InterruptedIOException -> if (error.message == "timeout") TIMEOUT else null

            else -> null
        }

        private fun general(error: Throwable): ErrorReason? = when (error) {
            is IOException -> FILE_ACCESS

            // Lo que lanzan los lectores de JSON y los números mal escritos.
            is IllegalArgumentException -> UNEXPECTED_DATA

            is IllegalStateException, is NullPointerException, is IndexOutOfBoundsException, is ClassCastException,
            is NoSuchElementException, is ArithmeticException, is UnsupportedOperationException, is ConcurrentModificationException,
            -> BUG

            else -> null
        }

        private fun Throwable.isNoSpace(): Boolean = message?.let { NO_SPACE_TEXT.containsMatchIn(it) } == true

        /** Por el nombre, para no atar este módulo a la base de datos (SQLCipher usa las mismas clases de Android). */
        private fun Throwable.isDatabase(): Boolean =
            generateSequence<Class<*>>(javaClass) { it.superclass }.any { it.name in DATABASE_CLASSES }
    }
}
