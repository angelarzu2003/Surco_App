package dev.angel.sonora.engine.streaming.net

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReachabilityTest {

    private val link = MutableStateFlow(Link(LinkState.NONE))
    private var internet = false
    private var probes = 0
    private val seen = mutableListOf<Boolean>()

    private fun TestScope.watch() {
        backgroundScope.launch {
            link.reachable {
                probes++
                internet
            }.collect { seen += it }
        }
        runCurrent()
    }

    @Test
    fun `a network confirmed by Android is trusted without asking anyone`() = runTest {
        link.value = Link(LinkState.CONFIRMED, 1)
        watch()

        assertEquals(listOf(true), seen)
        assertEquals(0, probes)
    }

    @Test
    fun `a Wi-Fi that Android does not confirm still counts when the internet answers`() = runTest {
        internet = true
        link.value = Link(LinkState.UNCONFIRMED, 1)
        watch()

        assertEquals(listOf(true), seen)
    }

    @Test
    fun `without an answer it is offline and recovers by itself`() = runTest {
        link.value = Link(LinkState.UNCONFIRMED, 1)
        watch()
        assertEquals(listOf(false), seen)

        internet = true
        advanceTimeBy(FIRST_RETRY_MS + 1)
        assertEquals(listOf(false, true), seen)
    }

    @Test
    fun `a dead Wi-Fi is asked less and less often`() = runTest {
        link.value = Link(LinkState.UNCONFIRMED, 1)
        watch()
        advanceTimeBy(RECHECK_MS)

        // 0, 5, 15, 35, 75 y 155 segundos.
        assertEquals(6, probes)
    }

    @Test
    fun `losing the network is offline at once and stops asking`() = runTest {
        internet = true
        link.value = Link(LinkState.UNCONFIRMED, 1)
        watch()

        link.value = Link(LinkState.NONE)
        runCurrent()
        advanceTimeBy(RECHECK_MS * 2)

        assertEquals(listOf(true, false), seen)
        assertEquals(1, probes)
    }

    @Test
    fun `moving to another unconfirmed network asks again`() = runTest {
        internet = true
        link.value = Link(LinkState.UNCONFIRMED, 1)
        watch()

        internet = false
        link.value = Link(LinkState.UNCONFIRMED, 2)
        runCurrent()

        assertEquals(listOf(true, false), seen)
    }
}
