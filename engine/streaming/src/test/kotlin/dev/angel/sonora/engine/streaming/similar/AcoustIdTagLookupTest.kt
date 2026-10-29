package dev.angel.sonora.engine.streaming.similar

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.model.AcousticFingerprint
import dev.angel.sonora.core.domain.model.AppSettings
import dev.angel.sonora.core.domain.model.InvalidTagKeyException
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.testing.FakeDeviceIntegrity
import dev.angel.sonora.core.testing.FakeSettingsRepository
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import java.io.IOException
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Contrato con AcoustID `/v2/lookup` (forma real de la respuesta con meta=recordings releasegroups). */
class AcoustIdTagLookupTest {

    private val server = MockWebServer()
    private val settings = FakeSettingsRepository()
    private lateinit var lookup: AcoustIdTagLookup
    private val print = AcousticFingerprint("AQADtEmUaEkS", 215)

    @Before
    fun setUp() {
        server.start()
        lookup =
            AcoustIdTagLookup(
                OkHttpClient(),
                StreamingConfig(acoustIdApiUrl = server.url("/v2/lookup").toString()),
                CurrentSettings(settings, FakeDeviceIntegrity()),
            )
    }

    @After
    fun tearDown() = server.close()

    private fun withKey() {
        settings.current.value = AppSettings(streaming = StreamingSettings(acoustIdKey = "app-key"))
    }

    @Test
    fun `without a key it is not available and asks nothing`() = runTest {
        assertFalse(lookup.available())
        assertTrue(lookup.lookup(print).isEmpty())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `posts the fingerprint and returns recordings by score, preferring the studio album`() = runTest {
        withKey()
        server.enqueue(
            MockResponse.Builder().code(200).body(
                """{"status":"ok","results":[
                  {"id":"b","score":0.61,"recordings":[{"id":"r3","title":"Luz de neon (en vivo)","artists":[{"name":"Faros"}],
                    "releasegroups":[{"id":"g3","title":"Directo","type":"Album","secondarytypes":["Live"]}]}]},
                  {"id":"a","score":0.97,"recordings":[
                    {"id":"r1","title":"Luz de neón","artists":[{"name":"Faros","joinphrase":" feat. "},{"name":"Ruta"}],
                     "releasegroups":[{"id":"g1","title":"Luz de neón","type":"Single"},{"id":"g2","title":"Ciudad","type":"Album"}]},
                    {"id":"r2","title":"Luz de neón","artists":[{"name":"Faros"},{"name":"Ruta"}]},
                    {"id":"r4","title":""}
                  ]}
                ]}""",
            ).build(),
        )
        val found = lookup.lookup(print)
        assertEquals(listOf("Luz de neón", "Luz de neón", "Luz de neon (en vivo)"), found.map { it.title })
        assertEquals("Faros feat. Ruta", found[0].artist)
        assertEquals("Ciudad", found[0].album)
        assertNull(found[1].album)
        assertEquals(0.97f, found[0].score)

        val body = server.takeRequest().body!!.utf8()
        assertTrue("client=app-key" in body && "duration=215" in body && "fingerprint=AQADtEmUaEkS" in body)
    }

    @Test
    fun `the key built into the app is used when the user has none, and the user's own wins`() = runTest {
        val builtIn = AcoustIdTagLookup(
            OkHttpClient(),
            StreamingConfig(acoustIdApiUrl = server.url("/v2/lookup").toString(), acoustIdBuiltInKey = "sonora-key"),
            CurrentSettings(settings, FakeDeviceIntegrity()),
        )
        assertTrue(builtIn.available())
        repeat(2) { server.enqueue(MockResponse.Builder().code(200).body("""{"status":"ok","results":[]}""").build()) }
        builtIn.lookup(print)
        assertTrue("client=sonora-key" in server.takeRequest().body!!.utf8())
        withKey()
        builtIn.lookup(print)
        assertTrue("client=app-key" in server.takeRequest().body!!.utf8())
    }

    @Test
    fun `an error from the service is reported, not swallowed`() = runTest {
        withKey()
        server.enqueue(
            MockResponse.Builder().code(400).body("""{"status":"error","error":{"code":4,"message":"invalid API key"}}""").build(),
        )
        assertThrows(InvalidTagKeyException::class.java) { kotlinx.coroutines.runBlocking { lookup.lookup(print) } }
        server.enqueue(MockResponse.Builder().code(503).body("<html>caído</html>").build())
        assertThrows(IOException::class.java) { kotlinx.coroutines.runBlocking { lookup.lookup(print) } }
    }
}
