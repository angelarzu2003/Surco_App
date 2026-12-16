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
import dev.angel.sonora.core.testing.FakeNetworkStatus
import dev.angel.sonora.core.testing.FakeProviderHealthStore
import dev.angel.sonora.core.testing.FakeRemoteTrackRepository
import dev.angel.sonora.core.testing.FakeSettingsRepository
import dev.angel.sonora.engine.streaming.chain.Clock
import dev.angel.sonora.engine.streaming.chain.ProviderHealth
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Con el mismo texto, a dos personas les salían canciones distintas: la búsqueda de YouTube la contestaba el plan con
 * mejor historial de reproducción de cada teléfono. Donde YouTube Music (NewPipe) había fallado al reproducir, buscaba
 * primero un servidor público de videos, que trae otros resultados.
 */
class SearchOrderTest {

    private class Provider(override val id: ProviderId, private val song: String) : SourceProvider {
        var searchFails = false
        var searches = 0

        override fun isEnabled(settings: StreamingSettings) = true

        override suspend fun search(query: String, limit: Int): List<RemoteTrack> {
            searches++
            if (searchFails) throw IOException("YouTube cambió")
            return listOf(RemoteTrack(TrackSource.YOUTUBE, song, song, "Artista", durationMs = 200_000))
        }

        override suspend fun resolve(track: RemoteTrack): List<StreamCandidate> = emptyList()
    }

    private val health = ProviderHealth(FakeProviderHealthStore(), ResilienceConfig(), Clock { 0L })

    private fun catalog(vararg providers: SourceProvider) = DefaultOnlineCatalog(
        providers = providers.toSet(),
        settings = CurrentSettings(FakeSettingsRepository(), FakeDeviceIntegrity()),
        remoteTracks = FakeRemoteTrackRepository(),
        health = health,
        config = StreamingConfig(),
        network = FakeNetworkStatus(),
    )

    @Test
    fun `youtube music answers the search even where it failed to play before`() = runTest {
        repeat(5) {
            health.recordFailure(ProviderId.NEWPIPE, 1_000, "403")
            health.recordSuccess(ProviderId.YTDLP, 200, null)
        }
        val newPipe = Provider(ProviderId.NEWPIPE, "musica")
        val publicServer = Provider(ProviderId.YTDLP, "videos")

        val found = catalog(newPipe, publicServer).searchIn(TrackSource.YOUTUBE, "canción")

        assertEquals(listOf("musica"), found?.map { it.sourceId })
        assertEquals(0, publicServer.searches)
    }

    @Test
    fun `the public server answers only when youtube music fails`() = runTest {
        val newPipe = Provider(ProviderId.NEWPIPE, "musica").apply { searchFails = true }
        val publicServer = Provider(ProviderId.YTDLP, "videos")

        val found = catalog(newPipe, publicServer).searchIn(TrackSource.YOUTUBE, "canción")

        assertEquals(listOf("videos"), found?.map { it.sourceId })
    }
}
