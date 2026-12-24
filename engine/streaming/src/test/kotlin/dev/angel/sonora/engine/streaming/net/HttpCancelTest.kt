package dev.angel.sonora.engine.streaming.net

import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Salir de una pantalla justo cuando llega la respuesta: cerrar la conexión en el hilo de la pantalla es
 * NetworkOnMainThreadException y la app se cerraba (2.0.110, página de un artista en línea; 23/12/2026).
 */
class HttpCancelTest {

    /** El hilo de la pantalla: lo pendiente espera en la cola hasta que la prueba lo corre en su propio hilo. */
    private class ScreenThread : CoroutineDispatcher() {
        private val queue = LinkedBlockingQueue<Runnable>()

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            queue.put(block)
        }

        fun runUntilDone(job: Job) {
            while (!job.isCompleted) queue.poll(WAIT_MS, TimeUnit.MILLISECONDS)?.run()
        }

        fun runNext() = checkNotNull(queue.poll(WAIT_S, TimeUnit.SECONDS)).run()
    }

    private val closedOn = ConcurrentLinkedQueue<Thread>()

    private fun body(): ResponseBody = object : ForwardingSource(Buffer().writeUtf8("{}")) {
        override fun close() {
            closedOn += Thread.currentThread()
            super.close()
        }
    }.buffer().asResponseBody()

    /** Contesta sin red y avisa con [answering] cuando la respuesta va a salir. */
    private fun client(answering: CountDownLatch) = OkHttpClient.Builder().addInterceptor { chain ->
        answering.countDown()
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_2).code(200).message("OK").body(body()).build()
    }.build()

    @Test
    fun `leaving a screen as the answer arrives never closes it on the screen thread`() {
        repeat(ROUNDS) { round ->
            val screen = ScreenThread()
            val answering = CountDownLatch(1)
            val call = client(answering).newCall(Request.Builder().url("https://example.com/").build())
            val job = CoroutineScope(screen).launch { call.read { it.body.string() } }
            screen.runNext()
            assertTrue(answering.await(WAIT_S, TimeUnit.SECONDS))
            // Cada vuelta sale en otro momento: antes, durante y después de que la respuesta llegue.
            Thread.sleep(0, round * STEP_NS)
            job.cancel()
            screen.runUntilDone(job)
        }

        assertEquals(0, closedOn.count { it === Thread.currentThread() })
    }

    private companion object {
        const val ROUNDS = 200
        const val STEP_NS = 4_000
        const val WAIT_MS = 5L
        const val WAIT_S = 5L
    }
}
