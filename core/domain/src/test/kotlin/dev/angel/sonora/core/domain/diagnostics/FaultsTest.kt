package dev.angel.sonora.core.domain.diagnostics

import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FaultsTest {

    private val noted = mutableListOf<Pair<ErrorCode, Throwable?>>()

    @Before
    fun listen() {
        Faults.sink = Faults.Sink { what, error, _ -> noted += what to error }
    }

    @After
    fun stop() {
        Faults.sink = null
    }

    @Test
    fun `cancelling is not a failure but running out of time is`() {
        listOf(CancellationException(), InterruptedException(), InterruptedIOException("interrupted"), IOException("Canceled"))
            .forEach { Faults.note(ErrorCode.LYRICS_SEARCH, it) }
        assertEquals(emptyList<Any>(), noted)

        val timeout = runBlocking {
            try {
                withTimeout(1) { kotlinx.coroutines.delay(1_000) }
                null
            } catch (e: TimeoutCancellationException) {
                e
            }
        }
        listOf(timeout, SocketTimeoutException(), InterruptedIOException("timeout")).forEach { Faults.note(ErrorCode.LYRICS_SEARCH, it) }
        assertEquals(3, noted.size)
    }

    @Test
    fun `a cancellation wrapped by the player is still a cancellation`() {
        Faults.note(ErrorCode.PLAY_PREPARE_NEXT, IOException("cargando", InterruptedIOException("interrupted")))
        Faults.note(ErrorCode.PLAY_PREPARE_NEXT, IOException("Resolución cancelada", CancellationException()))
        assertEquals(emptyList<Any>(), noted)

        Faults.note(ErrorCode.PLAY_PREPARE_NEXT, IOException("cargando", SocketTimeoutException()))
        Faults.note(ErrorCode.PLAY_PREPARE_NEXT, IOException("cargando", IOException("HTTP 403")))
        assertEquals(2, noted.size)
    }

    @Test
    fun `without anyone listening nothing happens`() {
        Faults.sink = null
        Faults.note(ErrorCode.PLAY_SONG, IOException())
    }

    /** Antes, un error que nadie atrapaba en una tarea de fondo cerraba la app y cortaba la música. */
    @Test
    fun `a background task that fails is noted and the next ones still run`() = runBlocking {
        val scope = backgroundScope(Dispatchers.Unconfined, ErrorCode.DATA_HISTORY)
        scope.launch { error("la base no se pudo leer") }.join()
        var ran = false
        scope.launch { ran = true }.join()

        assertTrue(ran)
        assertEquals(listOf(ErrorCode.DATA_HISTORY), noted.map { it.first })
    }
}
