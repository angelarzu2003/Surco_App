package dev.angel.sonora.core.domain.diagnostics

import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AwaitDetachedTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Test
    fun `cancelling does not wait for a connection that hangs`() = runBlocking {
        val hung = CountDownLatch(1)
        val started = CountDownLatch(1)
        val waiting = launch(Dispatchers.Default) {
            scope.awaitDetached {
                started.countDown()
                hung.await(HUNG_S, TimeUnit.SECONDS)
            }
        }
        started.await(HUNG_S, TimeUnit.SECONDS)
        val from = System.nanoTime()

        waiting.cancelAndJoin()

        val waited = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - from)
        hung.countDown()
        assertTrue("esperó $waited s", waited < HUNG_S / 2)
    }

    @Test
    fun `a time limit is kept although the work hangs`() = runBlocking {
        val hung = CountDownLatch(1)
        val from = System.nanoTime()

        val answer = withTimeoutOrNull(LIMIT_MS) { scope.awaitDetached { hung.await(HUNG_S, TimeUnit.SECONDS) } }

        val waited = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - from)
        hung.countDown()
        assertNull(answer)
        assertTrue("esperó $waited s", waited < HUNG_S / 2)
    }

    @Test
    fun `the work is told to stop when nobody waits any more`() = runBlocking {
        val stopped = CountDownLatch(1)

        withTimeoutOrNull(LIMIT_MS) {
            scope.awaitDetached {
                try {
                    awaitCancellation()
                } finally {
                    stopped.countDown()
                }
            }
        }

        assertTrue(stopped.await(HUNG_S, TimeUnit.SECONDS))
    }

    @Test
    fun `its result and its error reach whoever waits and the scope survives`() = runBlocking {
        assertEquals("bien", scope.awaitDetached { "bien" })
        val error = runCatching { scope.awaitDetached { throw IOException("sin red") } }.exceptionOrNull()
        assertTrue(error is IOException)
        assertTrue(scope.isActive)
    }

    private companion object {
        const val HUNG_S = 10L
        const val LIMIT_MS = 100L
    }
}
