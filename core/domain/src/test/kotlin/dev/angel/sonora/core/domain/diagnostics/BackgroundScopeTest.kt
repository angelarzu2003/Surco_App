package dev.angel.sonora.core.domain.diagnostics

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BackgroundScopeTest {

    private val noted = mutableListOf<Pair<ErrorCode, Throwable?>>()

    @Before
    fun listen() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        Faults.sink = Faults.Sink { what, error, _ -> noted += what to error }
    }

    @After
    fun stop() {
        Faults.sink = null
        Dispatchers.resetMain()
    }

    @Test
    fun `an unexpected error on a screen is noted and the screen keeps working`() {
        val screen = screenScope()
        screen.launch { throw IllegalStateException("database or disk is full") }
        var later = false
        screen.launch { later = true }

        assertTrue(later)
        assertEquals(ErrorCode.APP_BACKGROUND_TASK, noted.single().first)
        assertEquals("database or disk is full", noted.single().second?.message)
    }

    @Test
    fun `what feeds a screen tries again by itself and the failure is noted once`() = runTest {
        var reads = 0
        val library = flow {
            if (++reads < 4) throw IllegalStateException("database or disk is full")
            emit(250)
        }
        val screen = library.keepTrying().stateIn(this, SharingStarted.WhileSubscribed(), 0)

        assertEquals(250, screen.first { it > 0 })
        assertEquals(4, reads)
        assertEquals("database or disk is full", noted.single().second?.message)
        coroutineContext.cancelChildren()

        var tries = 0
        assertEquals("tu año", keepTrying { if (++tries < 3) throw IOException("sin espacio") else "tu año" })
    }

    @Test
    fun `a failure gives null and is noted, and cancelling still cancels`() {
        assertEquals(3, nullOnFault(ErrorCode.PLAYLIST_EXPORT) { 3 })
        assertNull(nullOnFault<Int>(ErrorCode.PLAYLIST_EXPORT) { throw IOException("sin espacio") })
        assertEquals(ErrorCode.PLAYLIST_EXPORT, noted.single().first)
        assertThrows(CancellationException::class.java) {
            nullOnFault<Int>(ErrorCode.PLAYLIST_EXPORT) { throw CancellationException("se cerró") }
        }
        assertEquals(1, noted.size)
    }
}
