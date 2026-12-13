package dev.angel.sonora.engine.streaming.provider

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
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OwnedFlacProviderTest {

    private val server = MockWebServer()
    private val certificate = HeldCertificate.Builder()
        .commonName("localhost")
        .addSubjectAlternativeName("127.0.0.1")
        .build()
    private val serverCertificates = HandshakeCertificates.Builder().heldCertificate(certificate).build()
    private val settings = FakeSettingsRepository()
    private lateinit var provider: OwnedFlacProvider
    private lateinit var finder: FakeFlacMusicFinder
    private lateinit var catalogUrl: String

    @Before
    fun setUp() {
        server.useHttps(serverCertificates.sslSocketFactory())
        server.start()
        val trustedCertificates = HandshakeCertificates.Builder()
            .addTrustedCertificate(certificate.certificate)
            .build()
        val client = OkHttpClient.Builder()
            .sslSocketFactory(trustedCertificates.sslSocketFactory(), trustedCertificates.trustManager)
            .build()
        catalogUrl = server.url("/").newBuilder().host("127.0.0.1").build().toString().trimEnd('/')
        settings.current.value = AppSettings(
            streaming = StreamingSettings(ownedFlacCatalogUrl = catalogUrl),
        )
        finder = FakeFlacMusicFinder()
        provider = OwnedFlacProvider(client, CurrentSettings(settings, FakeDeviceIntegrity()), finder)
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun `search and resolve use only the configured catalog`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"items":[{"id":"my-track","title":"Song","artist":"Artist","durationMs":180000}]}""")
                .build(),
        )
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"path":"media/song.flac","sampleRateHz":44100,"bitDepth":16,"sizeBytes":1000}""")
                .build(),
        )

        assertTrue(provider.isEnabled(settings.current.value.streaming))
        val track = provider.search("Song", 5).single()
        assertEquals(ProviderId.OWNED_FLAC.source, track.source)
        assertEquals("my-track", track.sourceId)
        val candidate = provider.resolve(track).single()

        assertEquals("$catalogUrl/media/song.flac", candidate.url)
        assertEquals("/v1/search", server.takeRequest().url.encodedPath)
        assertEquals("/v1/resolve", server.takeRequest().url.encodedPath)
        assertEquals(0, finder.searchCalls)
    }

    @Test
    fun `an unconfigured catalog uses the FLAC finder and resolves its download link`() = runTest {
        settings.current.value = AppSettings()
        val sourceId = "https://flacmusicfinder.top/s/abc/track.flac.html"
        finder.tracks = listOf(
            RemoteTrack(
                source = TrackSource.OWNED_FLAC,
                sourceId = sourceId,
                title = "Song",
                artist = "Artist",
                durationMs = 0,
                downloadable = true,
            ),
        )
        finder.resolved = FlacMusicFinderProvider.Resolved(
            directUrl = "https://node.hostuje.info/f-123.html",
            fileName = "Artist - Song.flac",
            sizeBytes = 1_000,
            meta = FlacMusicFinderProvider.FlacMeta(
                artist = "Artist",
                title = "Song",
                sampleRateHz = 44_100,
                channels = 2,
                bitsPerSample = 16,
                album = null,
                year = null,
                genre = null,
                trackNumber = null,
            ),
        )

        assertTrue(provider.isEnabled(settings.current.value.streaming))
        val track = provider.search("Artist Song", 5).single()
        val candidate = provider.resolve(track).single()

        assertEquals("Artist Song", finder.lastQuery)
        assertEquals(sourceId, track.sourceId)
        assertEquals("https://node.hostuje.info/f-123.html", candidate.url)
        assertEquals("audio/flac", candidate.mimeType)
        assertEquals(44_100, candidate.sampleRateHz)
        assertEquals(16, candidate.bitDepth)
        assertEquals(1_000L, candidate.sizeBytes)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `resolve rejects paths outside the owned media directory`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"path":"https://other.example/song.flac","sizeBytes":1000}""")
                .build(),
        )
        val track = RemoteTrack(
            source = TrackSource.OWNED_FLAC,
            sourceId = "my-track",
            title = "Song",
            artist = "Artist",
            durationMs = 180_000,
        )

        val failure = runCatching { provider.resolve(track) }.exceptionOrNull()

        assertTrue(failure is IOException)
    }

    private class FakeFlacMusicFinder : FlacMusicFinder {
        var lastQuery = ""
        var searchCalls = 0
        var tracks = emptyList<RemoteTrack>()
        lateinit var resolved: FlacMusicFinderProvider.Resolved

        override fun search(query: String, page: Int, popular: Boolean): List<RemoteTrack> {
            lastQuery = query
            searchCalls++
            return tracks.take(16)
        }

        override fun resolve(song: RemoteTrack): FlacMusicFinderProvider.Resolved = resolved

        override fun isFinderTrack(sourceId: String): Boolean = sourceId.startsWith("https://flacmusicfinder.top/s/")
    }
}
