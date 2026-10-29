package dev.angel.sonora.engine.streaming.provider

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.model.AppSettings
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.testing.FakeDeviceIntegrity
import dev.angel.sonora.core.testing.FakeSettingsRepository
import java.io.IOException
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Contrato con cada API: respuestas grabadas (forma real de oct. 2026) servidas por MockWebServer. */
class ProvidersTest {

    private val server = MockWebServer()
    private val client = OkHttpClient()
    private val settings = FakeSettingsRepository()
    private val integrity = FakeDeviceIntegrity()
    private lateinit var config: StreamingConfig

    @Before
    fun setUp() {
        server.start()
        val base = server.url("/").toString().trimEnd('/')
        config = StreamingConfig(audiusApiUrl = base, jamendoApiUrl = "$base/v3.0")
        settings.current.value = AppSettings(
            streaming = StreamingSettings(jamendoClientId = "abc123", pipedUrl = base, ytDlpUrl = base, ytDlpToken = "secreto"),
        )
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun json(body: String) = server.enqueue(MockResponse.Builder().code(200).body(body).build())

    @Test
    fun `audius search skips tracks that cannot be streamed and reads artwork and artist`() = runTest {
        json(
            """
            {"data":[
              {"id":"95wro","title":"Oculta","duration":71,"is_streamable":false,"user":{"name":"A"}},
              {"id":"mzXmz1","title":"On The Floor","duration":180,"genre":"Dubstep","is_streamable":true,
               "is_downloadable":false,"access":{"stream":true,"download":true},
               "artwork":{"150x150":"https://x/150.jpg","480x480":"https://x/480.jpg"},
               "user":{"name":"Ciara Graves","is_deactivated":false},"extra_field":{"nuevo":1}}
            ]}
            """.trimIndent(),
        )
        val results = AudiusProvider(client, config).search("floor", 10)

        assertEquals(listOf("mzXmz1"), results.map { it.sourceId })
        assertEquals("Ciara Graves", results.single().artist)
        assertEquals(180_000L, results.single().durationMs)
        assertEquals("https://x/480.jpg", results.single().artworkUrl)
        val request = server.takeRequest()
        assertEquals("Sonora", request.url.queryParameter("app_name"))
        assertEquals("floor", request.url.queryParameter("query"))
    }

    @Test
    fun `audius resolve asks for the signed URL without redirect`() = runTest {
        json("""{"data":"https://creatornode.audius.co/tracks/cidstream/abc?signature=x"}""")
        val candidates = AudiusProvider(client, config).resolve(remote(TrackSource.AUDIUS, "mzXmz1"))

        assertEquals("https://creatornode.audius.co/tracks/cidstream/abc?signature=x", candidates.single().url)
        assertEquals(ProviderId.AUDIUS, candidates.single().provider)
        assertEquals(320, candidates.single().bitrateKbps)
        assertEquals("true", server.takeRequest().url.queryParameter("no_redirect"))
    }

    @Test
    fun `jamendo offers the FLAC original first when the license allows downloads`() = runTest {
        json(
            """
            {"headers":{"status":"success","code":0,"error_message":"","results_count":1},
             "results":[{"id":"1848357","name":"mañana será tarde","duration":272,"artist_name":"fankel",
               "audio":"https://prod-1.storage.jamendo.com/?trackid=1848357&format=mp32",
               "audiodownload":"https://prod-1.storage.jamendo.com/download/track/1848357/flac/",
               "audiodownload_allowed":true}]}
            """.trimIndent(),
        )
        val candidates = JamendoProvider(
            client,
            config,
            CurrentSettings(settings, integrity),
        ).resolve(remote(TrackSource.JAMENDO, "1848357"))

        assertEquals(listOf("audio/flac", "audio/mpeg"), candidates.map { it.mimeType })
        val request = server.takeRequest()
        assertEquals("abc123", request.url.queryParameter("client_id"))
        assertEquals("flac", request.url.queryParameter("audiodlformat"))
    }

    @Test(expected = IOException::class)
    fun `jamendo reports API errors instead of returning nothing`() = runTest {
        json("""{"headers":{"status":"failed","code":5,"error_message":"Invalid client id"},"results":[]}""")
        JamendoProvider(client, config, CurrentSettings(settings, integrity)).search("rock", 5)
    }

    @Test
    fun `jamendo is off without a client id`() {
        val provider = JamendoProvider(client, config, CurrentSettings(settings, integrity))
        assertTrue(provider.isEnabled(StreamingSettings(jamendoClientId = "x")))
        assertEquals(false, provider.isEnabled(StreamingSettings(jamendoClientId = "")))
    }

    @Test
    fun `piped picks the best audio and reads the expiry from the URL`() = runTest {
        json(
            """
            {"title":"x","audioStreams":[
              {"url":"https://rr1.googlevideo.com/videoplayback?expire=1792900000&itag=140","mimeType":"audio/mp4","bitrate":130000,"videoOnly":false},
              {"url":"https://rr1.googlevideo.com/videoplayback?expire=1792900000&itag=251","mimeType":"audio/webm","codec":"opus","bitrate":160000,"contentLength":4000000,"videoOnly":false}
            ]}
            """.trimIndent(),
        )
        val candidates = PipedProvider(client, CurrentSettings(settings, integrity)).resolve(remote(TrackSource.YOUTUBE, "dQw4w9WgXcQ"))

        assertTrue(candidates.first().url.contains("itag=251"))
        assertEquals(160, candidates.first().bitrateKbps)
        assertEquals(1_792_900_000_000L, candidates.first().expiresAtMs)
        assertEquals("/streams/dQw4w9WgXcQ", server.takeRequest().url.encodedPath)
    }

    @Test(expected = IOException::class)
    fun `piped without audio streams is a failure so the chain moves on`() = runTest {
        json("""{"title":"x","audioStreams":[]}""")
        PipedProvider(client, CurrentSettings(settings, integrity)).resolve(remote(TrackSource.YOUTUBE, "dQw4w9WgXcQ"))
    }

    @Test
    fun `piped search keeps songs and cleans titles and topic channels`() = runTest {
        json(
            """
            {"items":[
              {"url":"/watch?v=wU26xVT_vBU","type":"stream","title":"One More Time (Official Audio)","uploaderName":"Daft Punk - Topic",
               "thumbnail":"https://lh3.googleusercontent.com/abc=w120-h120-l90-rw","duration":321},
              {"url":"/channel/UC123","type":"channel","title":"Daft Punk","duration":-1}
            ]}
            """.trimIndent(),
        )
        val results = PipedProvider(client, CurrentSettings(settings, integrity)).search("one more time", 10)

        assertEquals(1, results.size)
        assertEquals("wU26xVT_vBU", results.single().sourceId)
        assertEquals("One More Time", results.single().title)
        assertEquals("Daft Punk", results.single().artist)
        assertEquals("https://lh3.googleusercontent.com/abc=w544-h544-l90-rw", results.single().artworkUrl)
    }

    @Test
    fun `yt-dlp sends the token and maps its formats`() = runTest {
        json(
            """
            {"id":"dQw4w9WgXcQ","formats":[
              {"url":"https://rr2.googlevideo.com/a?itag=251","mime":"audio/webm; codecs=\"opus\"","abr":160.5,"asr":48000,"expires":1792900000,
               "http_headers":{"User-Agent":"Mozilla/5.0"}}
            ]}
            """.trimIndent(),
        )
        val candidates = YtDlpProvider(
            client,
            CurrentSettings(settings, integrity),
            settings,
        ).resolve(remote(TrackSource.YOUTUBE, "dQw4w9WgXcQ"))

        assertEquals(160, candidates.single().bitrateKbps)
        assertEquals(48_000, candidates.single().sampleRateHz)
        assertEquals("Mozilla/5.0", candidates.single().headers["User-Agent"])
        assertEquals("Bearer secreto", server.takeRequest().headers["Authorization"])
    }

    @Test
    fun `remote URIs round trip and reject foreign schemes`() {
        val uri = RemoteTrack.remoteUri(TrackSource.YOUTUBE, "dQw4w9WgXcQ")
        assertEquals(TrackSource.YOUTUBE to "dQw4w9WgXcQ", RemoteTrack.parseUri(uri))
        assertNull(RemoteTrack.parseUri("content://media/external/audio/media/42"))
        assertNull(RemoteTrack.parseUri("sonora://local/42"))
    }

    private fun remote(source: TrackSource, id: String) = RemoteTrack(source, id, "t", "a", durationMs = 1_000)

    @Test
    fun `on an untrusted device the providers that need credentials are switched off`() = runTest {
        val current = CurrentSettings(settings, integrity)
        assertTrue(YtDlpProvider(client, current, settings).isEnabled(current.get()))
        assertTrue(JamendoProvider(client, config, current).isEnabled(current.get()))

        integrity.report = integrity.report.copy(rooted = true)
        val untrusted = CurrentSettings(settings, integrity).get()
        assertEquals("", untrusted.ytDlpToken)
        assertTrue(!YtDlpProvider(client, current, settings).isEnabled(untrusted))
        assertTrue(!JamendoProvider(client, config, current).isEnabled(untrusted))
    }
}
