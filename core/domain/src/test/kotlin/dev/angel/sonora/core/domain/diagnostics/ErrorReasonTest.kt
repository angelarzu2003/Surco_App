package dev.angel.sonora.core.domain.diagnostics

import java.io.FileNotFoundException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.InvalidKeyException
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.assertEquals
import org.junit.Test

class ErrorReasonTest {

    private class Explained(override val reason: ErrorReason) :
        IOException("ya sabe por qué"),
        ExplainedError

    @Test
    fun `each error is explained`() {
        val expected = mapOf(
            null to ErrorReason.NONE,
            UnknownHostException("servidor") to ErrorReason.NO_INTERNET,
            Exception("Got HTML document, expected JSON response (latest url was: \"x\")") to ErrorReason.FORBIDDEN,
            SocketTimeoutException() to ErrorReason.TIMEOUT,
            InterruptedIOException("timeout") to ErrorReason.TIMEOUT,
            ConnectException("rechazada") to ErrorReason.CONNECTION_CUT,
            SSLHandshakeException("certificado") to ErrorReason.SECURE_CONNECTION,
            FileNotFoundException("a.mp3") to ErrorReason.FILE_MISSING,
            IOException("write failed: ENOSPC (No space left on device)") to ErrorReason.NO_SPACE,
            FileNotFoundException("open failed: ENOSPC (No space left on device)") to ErrorReason.NO_SPACE,
            IOException("cualquiera") to ErrorReason.FILE_ACCESS,
            NumberFormatException("x") to ErrorReason.UNEXPECTED_DATA,
            SecurityException() to ErrorReason.NO_PERMISSION,
            InvalidKeyException() to ErrorReason.KEY_OR_SIGNATURE,
            OutOfMemoryError() to ErrorReason.OUT_OF_MEMORY,
            NullPointerException() to ErrorReason.BUG,
            IndexOutOfBoundsException() to ErrorReason.BUG,
            IllegalStateException() to ErrorReason.BUG,
            Explained(ErrorReason.TOO_MANY_REQUESTS) to ErrorReason.TOO_MANY_REQUESTS,
            object : Exception("rara") {} to ErrorReason.OTHER,
        )
        expected.forEach { (error, reason) -> assertEquals("$error", reason, ErrorReason.of(error)) }
    }

    /** "Source error" por fuera, "sin internet" por dentro: importa lo de dentro. */
    @Test
    fun `the precise cause wins over the wrapper`() {
        assertEquals(ErrorReason.NO_INTERNET, ErrorReason.of(IllegalStateException("fuera", IOException(UnknownHostException()))))
        assertEquals(ErrorReason.BUG, ErrorReason.of(IllegalStateException("solo", object : Exception() {})))
    }

    @Test
    fun `a chain that points to itself ends`() {
        val first = IOException("uno")
        val second = IOException("dos", first)
        first.initCause(second)
        assertEquals(ErrorReason.FILE_ACCESS, ErrorReason.of(first))
    }

    @Test
    fun `http answers are told apart`() {
        val expected = mapOf(
            400 to ErrorReason.OTHER_HTTP,
            401 to ErrorReason.FORBIDDEN,
            403 to ErrorReason.FORBIDDEN,
            404 to ErrorReason.NOT_FOUND,
            410 to ErrorReason.NOT_FOUND,
            429 to ErrorReason.TOO_MANY_REQUESTS,
            500 to ErrorReason.SERVICE_DOWN,
            503 to ErrorReason.SERVICE_DOWN,
        )
        expected.forEach { (status, reason) -> assertEquals("$status", reason, ErrorReason.ofHttp(status)) }
    }
}
