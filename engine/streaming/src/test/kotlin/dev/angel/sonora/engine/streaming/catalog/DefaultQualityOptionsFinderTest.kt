package dev.angel.sonora.engine.streaming.catalog

import dev.angel.sonora.core.domain.config.ResilienceConfig
import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.model.AudioCodec
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.SourceProvider
import dev.angel.sonora.core.testing.FakeDeviceIntegrity
import dev.angel.sonora.core.testing.FakeLibraryRepository
import dev.angel.sonora.core.testing.FakeNetworkStatus
import dev.angel.sonora.core.testing.FakeProviderHealthStore
import dev.angel.sonora.core.testing.FakeSettingsRepository
import dev.angel.sonora.engine.streaming.chain.Clock
import dev.angel.sonora.engine.streaming.chain.OpenSourcePolicy
import dev.angel.sonora.engine.streaming.chain.ProviderHealth
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultQualityOptionsFinderTest {

    @Test
    fun `regular quality search still queries every non FLAC source`() = runTest {
        val sources = providers()
        val options = finder(sources).find("Song", "Artist", DURATION_MS)

        assertEquals(
            setOf(ProviderId.AUDIUS, ProviderId.JAMENDO, ProviderId.ARCHIVE, ProviderId.NEWPIPE),
            options.mapTo(mutableSetOf()) { it.candidate.provider },
        )
        assertEquals(0, sources.single { it.id == ProviderId.OWNED_FLAC }.searchCalls)
        sources.filter { it.id != ProviderId.OWNED_FLAC }.forEach { assertEquals(1, it.searchCalls) }
    }

    @Test
    fun `FLAC lookup queries only the owned FLAC source`() = runTest {
        val sources = providers()
        val options = finder(sources).findFlac("Song", "Artist", DURATION_MS)

        assertEquals(listOf(ProviderId.OWNED_FLAC), options.map { it.candidate.provider })
        assertEquals(1, sources.single { it.id == ProviderId.OWNED_FLAC }.searchCalls)
        sources.filter { it.id != ProviderId.OWNED_FLAC }.forEach { assertEquals(0, it.searchCalls) }
    }

    @Test
    fun `one failing provider does not suppress results from the others`() = runTest {
        val sources = providers().filter { it.id != ProviderId.OWNED_FLAC }
        sources.single { it.id == ProviderId.AUDIUS }.failSearch = true

        val options = finder(sources).find("Song", "Artist", DURATION_MS)

        assertEquals(
            setOf(ProviderId.JAMENDO, ProviderId.ARCHIVE, ProviderId.NEWPIPE),
            options.mapTo(mutableSetOf()) { it.candidate.provider },
        )
    }

    @Test
    fun `FLAC lookup reports missing catalog configuration instead of not found`() = runTest {
        val failure = runCatching {
            finder(providers().filter { it.id != ProviderId.OWNED_FLAC }).findFlac("Song", "Artist", DURATION_MS)
        }.exceptionOrNull()

        assertTrue(failure is IOException)
    }

    @Test
    fun `formats from every YouTube plan are joined`() = runTest {
        val newPipe = TestSourceProvider(ProviderId.NEWPIPE, formats = listOf(OPUS to 160))
        val direct = TestSourceProvider(ProviderId.INNERTUBE, canSearch = false, formats = listOf(AAC to 129))
        val backup = TestSourceProvider(ProviderId.YTDLP)

        val options = finder(listOf(newPipe, direct, backup)).find("Song", "Artist", DURATION_MS)

        assertEquals(setOf(AudioCodec.OPUS, AudioCodec.AAC), options.map { it.candidate.codec }.toSet())
        assertEquals("yt-dlp es lento: no hace falta si ya está Opus", 0, backup.resolveCalls)
    }

    @Test
    fun `when NewPipe gives no audio the slow plan adds the missing Opus`() = runTest {
        val newPipe = TestSourceProvider(ProviderId.NEWPIPE, formats = emptyList())
        val direct = TestSourceProvider(ProviderId.INNERTUBE, canSearch = false, formats = listOf(AAC to 129))
        val backup = TestSourceProvider(ProviderId.YTDLP, formats = listOf(OPUS to 160))

        val steps = finder(listOf(newPipe, direct, backup)).findProgressive("Song", "Artist", DURATION_MS).toList()

        assertTrue("AAC se muestra sin esperar", steps.any { step -> step.map { it.candidate.codec } == listOf(AudioCodec.AAC) })
        assertEquals(setOf(AudioCodec.OPUS, AudioCodec.AAC), steps.last().map { it.candidate.codec }.toSet())
    }

    @Test
    fun `a song with extras in its name is searched again without them`() = runTest {
        val strict = TestSourceProvider(ProviderId.AUDIUS, find = { query -> if ("official" in query.lowercase()) emptyList() else null })
        val options = finder(listOf(strict)).find("Song (Official Video)", "Artist", DURATION_MS)

        assertEquals(1, options.size)
        assertEquals(2, strict.searchCalls)
    }

    @Test
    fun `the exact title goes before remixes that also match`() = runTest {
        fun track(id: String, title: String, ms: Long) = RemoteTrack(TrackSource.JAMENDO, id, title, "Artist", durationMs = ms)
        val found = listOf(
            track("remix", "Song (Remix)", DURATION_MS),
            track("remix2", "Song (Club Mix)", DURATION_MS),
            track("original", "Song", DURATION_MS + 1_000),
        )
        val options = finder(listOf(TestSourceProvider(ProviderId.JAMENDO, find = { found }))).find("Song", "Artist", DURATION_MS)

        assertEquals("original", options.first().remote?.sourceId)
    }

    @Test
    fun `one FLAC result that fails does not discard the others`() = runTest {
        fun track(id: String) = RemoteTrack(TrackSource.OWNED_FLAC, id, "Song", "Artist", durationMs = DURATION_MS)
        val flac = TestSourceProvider(ProviderId.OWNED_FLAC, find = { listOf(track("roto"), track("bueno")) }).apply { brokenIds += "roto" }
        assertEquals("bueno", finder(listOf(flac)).findFlac("Song", "Artist", DURATION_MS).single().remote?.sourceId)

        flac.brokenIds += "bueno"
        assertTrue(runCatching { finder(listOf(flac)).findFlac("Song", "Artist", DURATION_MS) }.exceptionOrNull() is IOException)
    }

    @Test
    fun `a FLAC file named title - artist is recognized`() = runTest {
        val file = RemoteTrack(TrackSource.OWNED_FLAC, "file", "Artist", "Song", durationMs = 0)
        val flac = TestSourceProvider(ProviderId.OWNED_FLAC, find = { listOf(file) })
        val option = finder(listOf(flac)).findFlac("Song", "Artist", DURATION_MS).single()
        assertEquals("Song" to "Artist", option.title to option.artist)
    }

    @Test
    fun `a video uploaded by another channel is looked up by the artist in its title`() = runTest {
        val files = listOf(
            RemoteTrack(TrackSource.OWNED_FLAC, "remix", "Hips Don't Lie (Remix)", "Shakira", durationMs = 0),
            RemoteTrack(TrackSource.OWNED_FLAC, "buena", "Hips Don't Lie", "Shakira feat. Wyclef Jean", durationMs = 0),
        )
        val flac = TestSourceProvider(ProviderId.OWNED_FLAC, find = { files })
        val options = finder(listOf(flac)).findFlac("Shakira - Hips Don't Lie ft. Wyclef Jean", "7clouds Rock", DURATION_MS)
        assertEquals("buena", options.single().remote?.sourceId)
    }

    @Test
    fun `a FLAC that weighs like Hi-Res is opened even if it is far down the list`() = runTest {
        // Tres minutos: 41 MB son 1 822 kbps, más de lo que cabe en un CD; 300 MB, un disco entero.
        fun file(id: String, title: String, megabytes: Long) =
            RemoteTrack(TrackSource.OWNED_FLAC, id, title, "Artist", durationMs = 0, sizeBytes = megabytes * 1_000_000)
        val rows = (1..9).map { file("cd$it", "Song", 20) } +
            listOf(file("disco", "Song", 300), file("remix", "Song (Remix)", 45), file("hires", "Song", 41), file("hires2", "Song", 42))
        val flac = TestSourceProvider(ProviderId.OWNED_FLAC, find = { rows }).apply { hiResIds += "hires" }

        val options = finder(listOf(flac)).findFlac("Song", "Artist", DURATION_MS)

        assertEquals("solo se abren dos, como siempre", 2, flac.resolveCalls)
        assertEquals(listOf("hires", "cd1"), options.map { it.remote?.sourceId })
        assertEquals(QualityLevel.HI_RES, options.first().candidate.quality)
    }

    @Test
    fun `without any Hi-Res the first two are opened, as always`() = runTest {
        val rows = (1..4).map { RemoteTrack(TrackSource.OWNED_FLAC, "cd$it", "Song", "Artist", durationMs = 0, sizeBytes = 20_000_000) }
        val flac = TestSourceProvider(ProviderId.OWNED_FLAC, find = { rows }).apply { brokenIds += "cd1" }

        assertEquals("cd2", finder(listOf(flac)).findFlac("Song", "Artist", DURATION_MS).single().remote?.sourceId)
    }

    @Test
    fun `the CD quality and the Hi-Res of the same song are both offered`() = runTest {
        val archive = TestSourceProvider(ProviderId.ARCHIVE, formats = listOf(FLAC to null, FLAC_24 to null))

        val options = finder(listOf(archive)).find("Song", "Artist", DURATION_MS)

        assertEquals(listOf(QualityLevel.HI_RES, QualityLevel.LOSSLESS), options.map { it.candidate.quality })
    }

    @Test
    fun `the song that was tapped offers its own formats even if its name finds nothing`() = runTest {
        val archive = TestSourceProvider(ProviderId.ARCHIVE, formats = listOf(FLAC_24 to null, MP3 to 320), find = { emptyList() })

        val options = finder(listOf(archive)).findProgressive("Song", "Artist", DURATION_MS, "sonora://archive/disco/01.flac").last()

        assertEquals(listOf(QualityLevel.HI_RES, QualityLevel.HIGH), options.map { it.candidate.quality })
        assertEquals(setOf("disco/01.flac"), options.mapTo(mutableSetOf()) { it.remote?.sourceId })
        assertEquals("ya hay Hi-Res: buscar no suma nada", 0, archive.searchCalls)
    }

    @Test
    fun `the formats of the tapped YouTube song come without searching it again`() = runTest {
        val newPipe = TestSourceProvider(ProviderId.NEWPIPE, formats = listOf(OPUS to 160))
        val backup = TestSourceProvider(ProviderId.YTDLP)

        val options = finder(listOf(newPipe, backup)).findProgressive("Song", "Artist", DURATION_MS, "sonora://youtube/tocada").last()

        assertEquals("tocada", options.single().remote?.sourceId)
        assertEquals(listOf(0, 1, 0), listOf(newPipe.searchCalls, newPipe.resolveCalls, backup.resolveCalls))
    }

    @Test
    fun `a tapped song in CD quality keeps looking for the Hi-Res of the same song`() = runTest {
        val better = RemoteTrack(TrackSource.ARCHIVE, "hires", "Song", "Artist", durationMs = DURATION_MS)
        val archive = TestSourceProvider(ProviderId.ARCHIVE, formats = listOf(FLAC to null), find = { listOf(better) })
            .apply { hiResIds += "hires" }

        val options = finder(listOf(archive)).findProgressive("Song", "Artist", DURATION_MS, "sonora://archive/cd").last()

        assertEquals(listOf("hires", "cd"), options.map { it.remote?.sourceId })
    }

    @Test
    fun `where songs are not found by name, the records of the artist are read`() = runTest {
        fun track(id: String, title: String) = RemoteTrack(TrackSource.ARCHIVE, id, title, "Artist", durationMs = DURATION_MS)
        val concert = track("concierto", "Song").copy(live = true, downloadable = true, album = "En vivo")
        val archive = TestSourceProvider(ProviderId.ARCHIVE, formats = listOf(FLAC to null), find = { listOf(concert) })
        archive.byArtist = { artist -> listOf(track("otra", "Another"), track("disco", "Song")).filter { artist == "Artist" } }
        archive.hiResIds += "disco"

        val options = finder(listOf(archive)).find("Song", "Artist", DURATION_MS)

        assertEquals("la de estudio primero y el concierto al final", listOf("disco", "concierto"), options.map { it.remote?.sourceId })
        assertEquals(QualityLevel.HI_RES, options.first().candidate.quality)

        // Subida por otro canal: el artista es el que dice el título.
        val uploaded = finder(listOf(archive)).find("Artist - Song", "Some Channel", DURATION_MS)
        assertEquals(listOf("disco"), uploaded.map { it.remote?.sourceId })
    }

    @Test
    fun `when the tapped song is gone it is searched by its name`() = runTest {
        val newPipe = TestSourceProvider(ProviderId.NEWPIPE, formats = listOf(OPUS to 160)).apply { brokenIds += "borrada" }

        val options = finder(listOf(newPipe)).findProgressive("Song", "Artist", DURATION_MS, "sonora://youtube/borrada").last()

        assertEquals(ProviderId.NEWPIPE.key, options.single().remote?.sourceId)
    }

    @Test
    fun `the first FLAC is shown without waiting for the rest`() = runTest {
        val files = listOf("uno", "dos").map { RemoteTrack(TrackSource.OWNED_FLAC, it, "Song", "Artist", durationMs = DURATION_MS) }
        val flac = TestSourceProvider(ProviderId.OWNED_FLAC, find = { files })
        val first = finder(listOf(flac)).findFlacProgressive("Song", "Artist", DURATION_MS).first()
        assertEquals("uno", first.single().remote?.sourceId)
    }

    private fun finder(sources: List<TestSourceProvider>): DefaultQualityOptionsFinder {
        val config = StreamingConfig(ownedFlacCatalogUrl = "https://catalog.example")
        return DefaultQualityOptionsFinder(
            providers = sources.toSet(),
            settings = CurrentSettings(FakeSettingsRepository(), FakeDeviceIntegrity(), config),
            library = FakeLibraryRepository(),
            health = ProviderHealth(FakeProviderHealthStore(), ResilienceConfig(), Clock { 0L }),
            network = FakeNetworkStatus(),
            client = OkHttpClient(),
            config = config,
            policy = OpenSourcePolicy,
        )
    }

    private fun providers() = listOf(
        TestSourceProvider(ProviderId.AUDIUS),
        TestSourceProvider(ProviderId.JAMENDO),
        TestSourceProvider(ProviderId.ARCHIVE),
        TestSourceProvider(ProviderId.NEWPIPE),
        TestSourceProvider(ProviderId.OWNED_FLAC),
    )

    private class TestSourceProvider(
        override val id: ProviderId,
        override val canSearch: Boolean = true,
        /** Tipo y kbps de lo que entrega; null: lo normal de su fuente. */
        private val formats: List<Pair<String, Int?>>? = null,
        /** Lo que encuentra con cada búsqueda; null: la canción de siempre. */
        private val find: (String) -> List<RemoteTrack>? = { null },
    ) : SourceProvider {
        val brokenIds = mutableSetOf<String>()

        /** Los que al abrirlos resultan ser de 24 bits. */
        val hiResIds = mutableSetOf<String>()
        var resolveCalls = 0
        var searchCalls = 0
        var failSearch = false
        var byArtist: (String) -> List<RemoteTrack> = { emptyList() }

        override suspend fun songsBy(artist: String) = byArtist(artist)

        override fun isEnabled(settings: StreamingSettings) = true

        override suspend fun search(query: String, limit: Int): List<RemoteTrack> {
            searchCalls++
            if (failSearch) throw IOException("test provider failure")
            return find(query)?.take(limit) ?: listOf(
                RemoteTrack(
                    source = requireNotNull(id.source),
                    sourceId = id.key,
                    title = "Song",
                    artist = "Artist",
                    durationMs = DURATION_MS,
                ),
            )
        }

        override suspend fun resolve(track: RemoteTrack): List<StreamCandidate> {
            resolveCalls++
            if (track.sourceId in brokenIds) throw IOException("test provider failure")
            val flac = id == ProviderId.OWNED_FLAC
            return (formats ?: listOf(if (flac) "audio/flac" to null else "audio/mpeg" to 320)).map { (mime, kbps) ->
                StreamCandidate(
                    provider = id,
                    url = mediaUrl(id),
                    mimeType = mime.substringBefore(BITS),
                    bitrateKbps = kbps,
                    sampleRateHz = if (flac) 44_100 else null,
                    bitDepth = when {
                        track.sourceId in hiResIds || mime.endsWith(BITS) -> 24
                        flac -> 16
                        else -> null
                    },
                    sizeBytes = 1_000,
                )
            }
        }
    }

    private companion object {
        const val DURATION_MS = 180_000L
        const val OPUS = "audio/webm; codecs=\"opus\""
        const val AAC = "audio/mp4; codecs=\"mp4a.40.2\""
        const val MP3 = "audio/mpeg"
        const val FLAC = "audio/flac"
        const val BITS = " de 24 bits"
        const val FLAC_24 = FLAC + BITS

        fun mediaUrl(id: ProviderId): String = when (id) {
            ProviderId.AUDIUS -> "https://audio.example/song"
            ProviderId.JAMENDO -> "https://audio.jamendo.com/song"
            ProviderId.ARCHIVE -> "https://archive.org/download/song"
            ProviderId.NEWPIPE, ProviderId.INNERTUBE, ProviderId.YTDLP -> "https://rr1.googlevideo.com/song"
            ProviderId.OWNED_FLAC -> "https://catalog.example/media/song.flac"
            else -> error("Unexpected test provider: $id")
        }
    }
}
