package dev.angel.sonora.engine.streaming.catalog

import dev.angel.sonora.core.domain.config.ResilienceConfig
import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.BetterVersions
import dev.angel.sonora.core.domain.streaming.SourceProvider
import dev.angel.sonora.core.testing.FakeDeviceIntegrity
import dev.angel.sonora.core.testing.FakeLibraryRepository
import dev.angel.sonora.core.testing.FakeNetworkStatus
import dev.angel.sonora.core.testing.FakeProviderHealthStore
import dev.angel.sonora.core.testing.FakeSettingsRepository
import dev.angel.sonora.core.testing.testTrack
import dev.angel.sonora.engine.streaming.chain.Clock
import dev.angel.sonora.engine.streaming.chain.OpenSourcePolicy
import dev.angel.sonora.engine.streaming.chain.ProviderHealth
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import java.io.IOException
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Mejorar calidad": lo que se baja sin que nadie lo mire antes tiene que ser la misma grabación. */
class BetterVersionsTest {

    private val network = FakeNetworkStatus()
    private val song = testTrack(1).copy(
        title = "Hips Don't Lie",
        artist = "Shakira",
        durationMs = LENGTH,
        mimeType = "audio/mpeg",
        bitrateKbps = 96,
    )

    @Test
    fun `it offers one version of each better quality, the best first`() = runTest {
        val youTube = Source(ProviderId.NEWPIPE, formats = listOf(format(OPUS, 48), format(OPUS, 70), format(OPUS, 150), format(AAC, 129)))
        val jamendo = Source(ProviderId.JAMENDO, formats = listOf(format("audio/flac", bits = 16, hz = 44_100)))

        val better = finder(youTube, jamendo).findBetter(song, QualityLevel.LOW).options

        assertEquals(
            listOf(QualityLevel.LOSSLESS, QualityLevel.HIGH, QualityLevel.STANDARD),
            better.map { it.candidate.quality },
        )
        assertEquals("Alta es la de más kbps", 150, better[1].candidate.bitrateKbps)
    }

    @Test
    fun `remixes, other lengths, concerts and unverified copies are left out`() = runTest {
        val wrong = listOf(
            found("remix", title = "Hips Don't Lie (Remix)"),
            found("larga", ms = LENGTH + 5_000),
            found("concierto").copy(live = true),
            found("copia").copy(official = false),
            found("otra", artist = "Alguien Más"),
        )
        val youTube = Source(ProviderId.NEWPIPE, find = { wrong })

        assertEquals(NOTHING, finder(youTube).findBetter(song, QualityLevel.LOW))
        assertEquals("ninguna se abre", 0, youTube.resolves)
    }

    @Test
    fun `a video named after the artist, on the artist's channel, is the same song`() = runTest {
        val video = found("video", title = "Shakira - Hips Don't Lie (Official Video)", artist = "shakiraVEVO", ms = LENGTH + 2_000)
        val lyrics = found("otro canal", title = "Shakira - Hips Don't Lie (Lyrics)", artist = "7clouds")
        val youTube = Source(ProviderId.NEWPIPE, find = { listOf(lyrics, video) })

        assertEquals("video", finder(youTube).findBetter(song, QualityLevel.LOW).options.first().remote?.sourceId)
    }

    @Test
    fun `what does not improve is not offered`() = runTest {
        val youTube = Source(ProviderId.NEWPIPE, formats = listOf(format(OPUS, 70)))

        assertEquals(NOTHING, finder(youTube).findBetter(song, QualityLevel.STANDARD))
    }

    @Test
    fun `a high quality song is only looked for where there is lossless music`() = runTest {
        val youTube = Source(ProviderId.NEWPIPE)
        val audius = Source(ProviderId.AUDIUS)
        val flac = Source(ProviderId.OWNED_FLAC)
        val archive = Source(ProviderId.ARCHIVE, formats = listOf(format("audio/flac", bits = 24, hz = 96_000)))

        val better = finder(youTube, audius, flac, archive).findBetter(song, QualityLevel.HIGH).options

        assertEquals(listOf(QualityLevel.HI_RES), better.map { it.candidate.quality })
        assertEquals(listOf(0, 0, 0), listOf(youTube, audius, flac).map { it.searches })
    }

    @Test
    fun `the external FLAC catalogue is never asked, not even for a low quality song`() = runTest {
        val flac = Source(ProviderId.OWNED_FLAC, formats = listOf(format("audio/flac", bits = 16, hz = 44_100)))

        assertEquals(NOTHING, finder(flac).findBetter(song, QualityLevel.LOW))
        assertEquals(0, flac.searches)
    }

    @Test
    fun `a source that does not answer means asking again, unless another one already has it`() = runTest {
        val youTube = Source(ProviderId.NEWPIPE, find = { throw IOException("sin red") })
        assertEquals(ASK_AGAIN, finder(youTube).findBetter(song, QualityLevel.LOW))

        val audius = Source(ProviderId.AUDIUS, formats = listOf(format("audio/mpeg", 320)))
        val both = finder(youTube, audius).findBetter(song, QualityLevel.LOW)
        assertEquals(1, both.options.size)
        assertTrue(both.complete)

        // Está, pero no se pudo sacar el audio: también se pregunta otro rato.
        assertEquals(ASK_AGAIN, finder(Source(ProviderId.NEWPIPE, formats = emptyList())).findBetter(song, QualityLevel.LOW))

        network.canStream.value = false
        assertEquals(ASK_AGAIN, finder(audius).findBetter(song, QualityLevel.LOW))
    }

    @Test
    fun `half an answer is offered, but it asks again for what was missing`() = runTest {
        val blocked = Source(ProviderId.NEWPIPE, broken = true)
        val direct = Source(ProviderId.INNERTUBE, canSearch = false, formats = listOf(format(AAC, 129)))

        val half = finder(blocked, direct, Source(ProviderId.YTDLP, broken = true)).findBetter(song, QualityLevel.LOW)
        assertEquals(listOf(QualityLevel.STANDARD), half.options.map { it.candidate.quality })
        assertFalse(half.complete)

        val whole = finder(blocked, direct, Source(ProviderId.YTDLP)).findBetter(song, QualityLevel.LOW)
        assertEquals(listOf(QualityLevel.HIGH, QualityLevel.STANDARD), whole.options.map { it.candidate.quality })
        assertTrue("el plan lento sí tenía el Opus", whole.complete)
    }

    @Test
    fun `what only the backup search did not find is not settled`() = runTest {
        val blocked = Source(ProviderId.NEWPIPE, find = { throw IOException("bloqueado") })

        assertEquals(ASK_AGAIN, finder(blocked, Source(ProviderId.YTDLP, find = { emptyList() })).findBetter(song, QualityLevel.LOW))
        assertTrue(finder(blocked, Source(ProviderId.YTDLP)).findBetter(song, QualityLevel.LOW).complete)
        assertEquals(NOTHING, finder(Source(ProviderId.NEWPIPE, find = { emptyList() }), blocked).findBetter(song, QualityLevel.LOW))
    }

    @Test
    fun `a downloaded song is not searched in its own source`() = runTest {
        val youTube = Source(ProviderId.NEWPIPE)
        val downloaded = song.copy(source = TrackSource.YOUTUBE, uri = "sonora://youtube/v1", mimeType = AAC, bitrateKbps = 48)

        val better = finder(youTube).findBetter(downloaded, QualityLevel.LOW).options

        assertEquals("v1", better.first().remote?.sourceId)
        assertEquals(0, youTube.searches)
    }

    @Test
    fun `without an artist it uses the one in the title, and without that it does not guess`() = runTest {
        val youTube = Source(ProviderId.NEWPIPE)

        val named = song.copy(title = "Shakira - Hips Don't Lie", artist = "")
        assertEquals(QualityLevel.HIGH, finder(youTube).findBetter(named, QualityLevel.LOW).options.first().candidate.quality)

        youTube.searches = 0
        assertEquals(NOTHING, finder(youTube).findBetter(song.copy(title = "Pista 04", artist = ""), QualityLevel.LOW))
        assertEquals(0, youTube.searches)
    }

    @Test
    fun `each source gets two searches at most`() = runTest {
        val youTube = Source(ProviderId.NEWPIPE, find = { emptyList() })
        val video = song.copy(title = "Shakira - Hips Don't Lie (Official Video) ft. Wyclef Jean", artist = "7clouds")

        finder(youTube).findBetter(video, QualityLevel.LOW)

        assertEquals(2, youTube.searches)
    }

    @Test
    fun `YouTube plans are asked one after another until there is Opus`() = runTest {
        val direct = Source(ProviderId.INNERTUBE, canSearch = false, formats = listOf(format(AAC, 129)))
        val newPipe = Source(ProviderId.NEWPIPE, formats = listOf(format(OPUS, 150)))
        val slow = Source(ProviderId.YTDLP)

        val better = finder(newPipe, direct, slow).findBetter(song, QualityLevel.LOW)

        assertEquals(QualityLevel.HIGH, better.options.first().candidate.quality)
        assertEquals(listOf(1, 0, 0), listOf(newPipe, direct, slow).map { it.resolves })
    }

    @Test
    fun `the plan that only has AAC is not asked when another one already gave it`() = runTest {
        val direct = Source(ProviderId.INNERTUBE, canSearch = false, formats = listOf(format(AAC, 129)))
        val newPipe = Source(ProviderId.NEWPIPE, formats = listOf(format(AAC, 129)))
        val slow = Source(ProviderId.YTDLP, formats = listOf(format(AAC, 129)))

        val better = finder(newPipe, direct, slow).findBetter(song, QualityLevel.LOW)

        assertEquals(listOf(QualityLevel.STANDARD), better.options.map { it.candidate.quality })
        assertTrue(better.complete)
        assertEquals(listOf(1, 0, 1), listOf(newPipe, direct, slow).map { it.resolves })
    }

    @Test
    fun `a song that is not found by its name is looked for in the records of its artist`() = runTest {
        val flac = listOf(format("audio/flac", bits = 24))
        val archive = Source(ProviderId.ARCHIVE, formats = flac, find = { emptyList() })
        archive.byArtist = listOf(found("otra", title = "Whenever, Wherever"), found("buena"))
        assertEquals(QualityLevel.HI_RES, finder(archive).findBetter(song, QualityLevel.LOW).options.single().candidate.quality)

        val byName = Source(ProviderId.ARCHIVE, formats = flac)
        byName.byArtist = listOf(found("del artista"))
        assertEquals("la de su nombre gana", "a", finder(byName).findBetter(song, QualityLevel.LOW).options.single().remote?.sourceId)
    }

    private fun finder(vararg sources: Source): DefaultQualityOptionsFinder {
        val config = StreamingConfig()
        return DefaultQualityOptionsFinder(
            providers = sources.toSet(),
            settings = CurrentSettings(FakeSettingsRepository(), FakeDeviceIntegrity(), config),
            library = FakeLibraryRepository(),
            health = ProviderHealth(FakeProviderHealthStore(), ResilienceConfig(), Clock { 0L }),
            network = network,
            client = OkHttpClient(),
            config = config,
            policy = OpenSourcePolicy,
        )
    }

    private fun found(id: String, title: String = "Hips Don't Lie", artist: String = "Shakira", ms: Long = LENGTH) =
        RemoteTrack(TrackSource.YOUTUBE, id, title, artist, durationMs = ms)

    private class Format(val mime: String, val kbps: Int?, val bits: Int?, val hz: Int?)

    private fun format(mime: String, kbps: Int? = null, bits: Int? = null, hz: Int? = null) = Format(mime, kbps, bits, hz)

    /** Una fuente que tiene la canción en [formats], salvo que [find] diga otra cosa; [broken]: la encuentra y no da el audio. */
    private class Source(
        override val id: ProviderId,
        override val canSearch: Boolean = true,
        private val formats: List<Format> = listOf(Format(OPUS, 150, null, null)),
        private val broken: Boolean = false,
        private val find: (() -> List<RemoteTrack>)? = null,
    ) : SourceProvider {
        var searches = 0
        var resolves = 0
        var byArtist = emptyList<RemoteTrack>()

        override suspend fun songsBy(artist: String) = byArtist

        override fun isEnabled(settings: StreamingSettings) = true

        override suspend fun search(query: String, limit: Int): List<RemoteTrack> {
            searches++
            return find?.invoke() ?: listOf(RemoteTrack(requireNotNull(id.source), "a", "Hips Don't Lie", "Shakira", durationMs = LENGTH))
        }

        override suspend fun resolve(track: RemoteTrack): List<StreamCandidate> {
            resolves++
            if (broken) throw IOException("confirma que no eres un bot")
            return formats.map { StreamCandidate(id, HOSTS.getValue(id), it.mime, it.kbps, it.hz, it.bits, sizeBytes = 1_000) }
        }
    }

    private companion object {
        val NOTHING = BetterVersions()
        val ASK_AGAIN = BetterVersions(complete = false)
        const val LENGTH = 218_000L
        const val OPUS = "audio/webm; codecs=\"opus\""
        const val AAC = "audio/mp4; codecs=\"mp4a.40.2\""
        const val YOUTUBE_AUDIO = "https://rr1.googlevideo.com/song"
        val HOSTS = mapOf(
            ProviderId.AUDIUS to "https://audio.example/song",
            ProviderId.JAMENDO to "https://audio.jamendo.com/song",
            ProviderId.ARCHIVE to "https://archive.org/download/song",
            ProviderId.NEWPIPE to YOUTUBE_AUDIO,
            ProviderId.INNERTUBE to YOUTUBE_AUDIO,
            ProviderId.YTDLP to YOUTUBE_AUDIO,
            ProviderId.OWNED_FLAC to "https://catalog.example/media/song.flac",
        )
    }
}
