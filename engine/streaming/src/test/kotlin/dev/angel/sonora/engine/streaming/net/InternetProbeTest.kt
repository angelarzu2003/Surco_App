package dev.angel.sonora.engine.streaming.net

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class InternetProbeTest {

    private val server = MockWebServer()

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.close()

    private fun probe() = InternetProbe({ OkHttpClient() }, listOf(server.url("/a").toString(), server.url("/b").toString()))

    @Test
    fun `an empty answer is internet`() = runBlocking {
        server.enqueue(MockResponse(code = 204))
        assertTrue(probe().reachable())
    }

    @Test
    fun `the second address counts when the first one is blocked`() = runBlocking {
        server.enqueue(MockResponse(code = 403))
        server.enqueue(MockResponse(code = 204))
        assertTrue(probe().reachable())
    }

    @Test
    fun `the login page of a public Wi-Fi is not internet`() = runBlocking {
        repeat(2) { server.enqueue(MockResponse(code = 200, body = "<html>Entra</html>")) }
        assertFalse(probe().reachable())
    }

    @Test
    fun `nobody answering is not internet`() = runBlocking {
        val probe = probe()
        server.close()
        assertFalse(probe.reachable())
    }
}
