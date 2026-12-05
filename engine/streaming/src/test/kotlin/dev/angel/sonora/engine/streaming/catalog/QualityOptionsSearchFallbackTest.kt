package dev.angel.sonora.engine.streaming.catalog

import dev.angel.sonora.core.domain.config.ResilienceConfig
import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.model.ProviderId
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
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * "Opciones de calidad" buscaba solo con el plan de YouTube de mejor historial. Si ese era InnerTube (que no busca:
 * solo resuelve), o si su búsqueda fallaba, YouTube no daba ningún formato aunque NewPipe sí podía.
 */
class QualityOptionsSearchFallbackTest {

    private val song = RemoteTrack(TrackSource.YOUTUBE, "abc", "Get Lucky", "Daft Punk", durationMs = 248_000)

    private class Provider(override val id: ProviderId, override val canSearch: Boolean = true) : SourceProvider {
        var searchFails = false
        var resolveFails = false
        var searches = 0
        var results = listOf(RemoteTrack(TrackSource.YOUTUBE, "abc", "Get Lucky", "Daft Punk", durationMs = 248_000))

        override fun isEnabled(settings: StreamingSettings) = true

        override suspend fun search(query: String, limit: Int): List<RemoteTrack> {
            searches++
            if (searchFails) throw IOException("YouTube cambió")
            return results
        }

        override suspend fun resolve(track: RemoteTrack): List<StreamCandidate> = if (resolveFails) {
            throw IOException("403")
        } else {
            listOf(
                StreamCandidate(
                    id,
                    "https://rr1.googlevideo.com/videoplayback?id=${track.sourceId}",
                    "audio/webm; codecs=\"opus\"",
                    160,
                    sizeBytes = 1,
                ),
            )
        }
    }

    private val health = ProviderHealth(FakeProviderHealthStore(), ResilienceConfig(), Clock { 0L })

    private fun finder(vararg providers: SourceProvider) = DefaultQualityOptionsFinder(
        providers = providers.toSet(),
        settings = CurrentSettings(FakeSettingsRepository(), FakeDeviceIntegrity()),
        library = FakeLibraryRepository(),
        health = health,
        network = FakeNetworkStatus(),
        client = OkHttpClient(),
        config = StreamingConfig(),
        policy = OpenSourcePolicy,
    )

    /** Como en un teléfono donde NewPipe falló al reproducir y InnerTube lo rescató varias veces. */
    private suspend fun innerTubeRanksFirst() {
        repeat(5) {
            health.recordFailure(ProviderId.NEWPIPE, 1_000, "403")
            health.recordSuccess(ProviderId.INNERTUBE, 200, null)
        }
        assertEquals(ProviderId.INNERTUBE, health.order(listOf(ProviderId.NEWPIPE, ProviderId.INNERTUBE)).first())
    }

    @Test
    fun `youtube formats appear even when the best ranked plan cannot search`() = runTest {
        innerTubeRanksFirst()
        val newPipe = Provider(ProviderId.NEWPIPE)
        val innerTube = Provider(ProviderId.INNERTUBE, canSearch = false)

        val options = finder(newPipe, innerTube).find(song.title, song.artist, song.durationMs)

        assertEquals(1, newPipe.searches)
        assertEquals(listOf(ProviderId.NEWPIPE), options.map { it.candidate.provider }.distinct())
    }

    @Test
    fun `a failed search falls back to the next plan of the same source`() = runTest {
        val newPipe = Provider(ProviderId.NEWPIPE).apply { searchFails = true }
        val ytDlp = Provider(ProviderId.YTDLP)

        val options = finder(newPipe, ytDlp).find(song.title, song.artist, song.durationMs)

        assertEquals(listOf(ProviderId.YTDLP), options.map { it.candidate.provider }.distinct())
    }

    @Test
    fun `when the plan that found the song cannot get its audio another plan of the source resolves it`() = runTest {
        val newPipe = Provider(ProviderId.NEWPIPE).apply { resolveFails = true }
        val innerTube = Provider(ProviderId.INNERTUBE, canSearch = false)

        val options = finder(newPipe, innerTube).find(song.title, song.artist, song.durationMs)

        assertEquals(listOf(ProviderId.INNERTUBE), options.map { it.candidate.provider }.distinct())
    }

    @Test
    fun `a plan that finds other songs gives way to the next one`() = runTest {
        val newPipe = Provider(ProviderId.NEWPIPE).apply {
            results = listOf(RemoteTrack(TrackSource.YOUTUBE, "zzz", "Instant Crush", "Daft Punk", durationMs = 337_000))
        }
        val ytDlp = Provider(ProviderId.YTDLP).apply {
            results =
                listOf(RemoteTrack(TrackSource.YOUTUBE, "abc", "Daft Punk - Get Lucky (Official Audio)", "Daft Punk", durationMs = 249_000))
        }

        val options = finder(newPipe, ytDlp).find(song.title, song.artist, song.durationMs)

        assertEquals(listOf(ProviderId.YTDLP), options.map { it.candidate.provider }.distinct())
    }
}
