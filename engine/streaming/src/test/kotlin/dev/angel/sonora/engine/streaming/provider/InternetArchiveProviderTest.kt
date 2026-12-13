package dev.angel.sonora.engine.streaming.provider

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TrackSource
import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** Contrato con la búsqueda y los metadatos de archive.org (forma real de sus respuestas). */
class InternetArchiveProviderTest {

    private val server = MockWebServer()
    private lateinit var provider: InternetArchiveProvider

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = when {
                    request.url.queryParameter("q").orEmpty().startsWith("(concierto)") -> CONCERT_SEARCH
                    request.url.encodedPath == "/metadata/CON1" -> CONCERT
                    request.url.encodedPath.startsWith("/search") -> """{"response":{"numFound":1,"docs":[{"identifier":"NS050"}]}}"""
                    request.url.encodedPath == "/metadata/NS050" -> METADATA
                    else -> return MockResponse.Builder().code(404).build()
                }
                return MockResponse.Builder().code(200).body(body).build()
            }
        }
        server.start()
        val base = server.url("/").toString().trimEnd('/')
        val config = StreamingConfig(
            archiveSearchUrl = "$base/search",
            archiveMetadataUrl = "$base/metadata",
            archiveDownloadUrl = "https://archive.org/download",
            archiveImageUrl = "https://archive.org/services/img",
        )
        provider = InternetArchiveProvider(OkHttpClient(), config)
    }

    @After
    fun tearDown() = server.close()

    @Test
    fun `search lists the songs of the matching records, best match first`() = runTest {
        val tracks = provider.search("swing low", 10)
        assertEquals(listOf("Swing Low", "Christmas with Mr. Rice"), tracks.map { it.title })
        val swing = tracks.first()
        assertEquals("NS050/03-Cocolixe_Swing-Low.flac", swing.sourceId)
        assertEquals("Cocolixe", swing.artist) // el del archivo, no el del sello
        assertEquals("Another Day, Another Way", swing.album)
        assertEquals(200_430, swing.durationMs)
        assertEquals("https://archive.org/services/img/NS050", swing.artworkUrl)
        assertEquals("http://creativecommons.org/licenses/by-nc-sa/4.0/", swing.licenseUrl)
        assertEquals(241_000, tracks[1].durationMs) // "4:01"
        val query = server.takeRequest().url.queryParameter("q").orEmpty()
        assertEquals(true, query.startsWith("(swing low) AND mediatype:(audio OR etree)"))
    }

    @Test
    fun `the same song is offered in FLAC first, then MP3`() = runTest {
        val track = RemoteTrack(TrackSource.ARCHIVE, "NS050/03-Cocolixe_Swing-Low.flac", "Swing Low", "Cocolixe", durationMs = 1)
        val candidates = provider.resolve(track)
        assertEquals(listOf("audio/flac", "audio/mpeg"), candidates.map { it.mimeType })
        assertEquals("https://archive.org/download/NS050/03-Cocolixe_Swing-Low.flac", candidates.first().url)
        assertEquals(192, candidates[1].bitrateKbps)
    }

    @Test
    fun `fingerprints and private files are not songs, and concerts are marked`() = runTest {
        val concert = provider.search("concierto", 10).single()
        assertEquals("CON1/t01.flac", concert.sourceId)
        assertEquals(true, concert.live)
        assertEquals("Tema", concert.title)
        assertEquals("Banda", concert.artist)
        assertEquals(false, concert.downloadable)
    }

    private companion object {
        const val CONCERT_SEARCH = """{"response":{"docs":[{"identifier":"CON1"}]}}"""
        val CONCERT = """
            {"metadata":{"identifier":"CON1","title":"En vivo","creator":"Banda","collection":["Banda","etree","stream_only"]},
             "files":[
              {"name":"t01.flac","source":"original","format":"Flac","title":"04 Tema ->","artist":"Unknown Artist","length":"200"},
              {"name":"t01.ffp","source":"original","format":"Flac FingerPrint","title":"Huella","length":"200"},
              {"name":"t02.flac","source":"original","format":"Flac","title":"Privado","length":"200","private":"true"}
             ]}
        """.trimIndent()
        val METADATA = """
            {"metadata":{"identifier":"NS050","title":"Another Day, Another Way","creator":["No-Source Netlabel"],
              "licenseurl":"http://creativecommons.org/licenses/by-nc-sa/4.0/"},
             "files":[
              {"name":"01-Rice.flac","source":"original","format":"Flac","title":"Christmas with Mr. Rice","length":"4:01","track":"1/15"},
              {"name":"03-Cocolixe_Swing-Low.flac","source":"original","format":"Flac","title":"Swing Low","artist":"Cocolixe",
               "length":"200.43","track":"3/15","size":"30000000"},
              {"name":"03-Cocolixe_Swing-Low.mp3","source":"derivative","format":"VBR MP3","length":"200.43","bitrate":"192",
               "size":"4800000"},
              {"name":"cover.jpg","source":"original","format":"JPEG"}
             ]}
        """.trimIndent()
    }
}
